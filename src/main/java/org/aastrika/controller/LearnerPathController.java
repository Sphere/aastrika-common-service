package org.aastrika.controller;

import java.util.List;

import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.service.LearnerPathService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * Learner path, migrated as-is from sb-cb-ext's {@code LearnerPathController}. Paths, bodies and status
 * codes match the source so the ui-proxy {@code learnerPathV2} route (which wraps this raw body as
 * {@code {data, status}}) switches by base URL only — hence no {@code AppResponse} envelope on success
 * (errors, such as a POST missing a key column, use the service-wide envelope). As in the
 * source, {@code userid} comes from the body/query; the ui-proxy checks it against the session.
 *
 * <p>Both endpoints use {@link LearnerPathDto}, not an entity. sb-cb-ext's controller took and
 * returned its Cassandra entity ({@code org.sunbird.learnerPath.repository.model.LearnerPath}) directly,
 * as the {@code POST} body and as the {@code GET} list items. Here the DTO keeps that same JSON contract,
 * and the {@code asha_learnerpath} table is mapped separately by the {@code LearnerPath} entity, so a
 * change to the table mapping does not change the API body.
 */
@RestController
public class LearnerPathController {

    private final LearnerPathService learnerPathService;

    public LearnerPathController(LearnerPathService learnerPathService) {
        this.learnerPathService = learnerPathService;
    }

    /** Insert or update one learner-path row; returns the saved object. 400 if a key column is missing. */
    @PostMapping("/learnerpath")
    public ResponseEntity<LearnerPathDto> createOrUpdateLearnerPath(@Valid @RequestBody LearnerPathDto learnerPath) {
        return ResponseEntity.ok(learnerPathService.insertOrUpdate(learnerPath));
    }

    /** The user's learner path plus passbook items; 404 with nobody when there are none (as in sb-cb-ext). */
    @GetMapping("/learnerpath")
    public ResponseEntity<List<LearnerPathDto>> getLearnerPath(
            @RequestParam(value = "userId") String userId,
            @RequestParam(value = "courseId", required = false) String courseId) {
        List<LearnerPathDto> merged = learnerPathService.getLearnerPath(userId, courseId);
        if (merged.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(merged);
    }
}
