package org.aastrika.service.impl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aastrika.client.ContentClient;
import org.aastrika.dto.request.AcquiredDetail;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.aastrika.dto.request.CompetencyDetail;
import org.aastrika.dto.request.PassbookUpdateRequest;
import org.aastrika.exception.ApiException;
import org.aastrika.service.AssessmentInfoService;
import org.aastrika.service.CompetencyPassbookService;
import org.aastrika.service.PassbookService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

/**
 * Competency-level passbook update for assessment submit.
 *
 * <p>Only competency courses ({@code competency: true}) are handled here: each depth-1 child of such a
 * course is one level assessment, and the child's {@code index} is the level. Normal courses are
 * recorded by the course-completion flow, not here.
 *
 * <p>Flow: passed? → course hierarchy → competency course? → child index (level) →
 * {@code competencies_v1[0]} (competency) → {@link PassbookService#updatePassbook}. Every outcome is
 * returned as a status; nothing is thrown back to the submit.
 */
@Service
@Slf4j
public class CompetencyPassbookServiceImpl implements CompetencyPassbookService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String TYPE_NAME = "competency";
    private static final String ACQUIRED_CHANNEL = "selfAssessment";
    private static final String ALREADY_EXISTS_MESSAGE = "Passbook entry already exist";

    // Response statuses
    static final String ADDED = "ADDED";
    static final String ALREADY_EXISTS = "ALREADY_EXISTS";
    static final String NOT_PASSED = "NOT_PASSED";
    static final String NOT_APPLICABLE = "NOT_APPLICABLE";
    static final String FAILED = "FAILED";

    private final ContentClient contentClient;
    private final PassbookService passbookService;
    private final AssessmentInfoService assessmentInfoService;
    private final double defaultPassPercentage;

    public CompetencyPassbookServiceImpl(ContentClient contentClient, PassbookService passbookService,
                                         AssessmentInfoService assessmentInfoService,
                                         @Value("${assessment.default-pass-percentage:60}") double defaultPassPercentage) {
        this.contentClient = contentClient;
        this.passbookService = passbookService;
        this.assessmentInfoService = assessmentInfoService;
        this.defaultPassPercentage = defaultPassPercentage;
    }

    @Override
    public Map<String, Object> recordLevel(String userId, AssessmentSubmitRequest request, Map<String, Object> score) {
        try {
            double result = score.get("result") instanceof Number n ? n.doubleValue() : 0d;
            // 1) passed? (pass percentage comes from the request, as the proxy does today)
            double passPercentage = request.getPassPercentage() == null ? defaultPassPercentage : request.getPassPercentage();
            if (result < passPercentage) {
                return status(NOT_PASSED, "Score " + result + " is below pass percentage " + passPercentage);
            }

            String courseId = request.getCourseId();
            String contentId = request.getIdentifier();
            if (courseId == null || courseId.isBlank()) {
                return status(NOT_APPLICABLE, "courseId not provided in the request");
            }

            // 2) course hierarchy
            Map<String, Object> course = contentClient.getHierarchyContent(courseId);
            if (course == null) {
                return failed(userId, contentId, "Course hierarchy not found for " + courseId);
            }

            // 3) competency course? normal courses belong to the course-completion flow
            if (!Boolean.TRUE.equals(course.get("competency"))) {
                return status(NOT_APPLICABLE, "Course " + courseId + " is not a competency course");
            }

            // 4) level = index of the assessment among the course's depth-1 children
            Integer level = findLevel(course, contentId);
            if (level == null) {
                return failed(userId, contentId,
                        "Assessment " + contentId + " is not a depth-1 child of course " + courseId);
            }

            // 5) competency from competencies_v1 (a JSON string)
            Map<String, Object> competency = firstCompetency(course.get("competencies_v1"));
            if (competency == null || competency.get("competencyId") == null) {
                return failed(userId, contentId, "competencies_v1 missing on course " + courseId);
            }
            String competencyId = String.valueOf(competency.get("competencyId"));
            String competencyName = competency.get("competencyName") == null
                    ? "" : String.valueOf(competency.get("competencyName"));

            // attempt row in user_assessment_info, moved from the UI proxy (never throws); commented out for testing
            // assessmentInfoService.save(userId, request, score);

            // 6) add the passbook entry (existing passbook rules apply: typeName, duplicates, createdBy)
            PassbookUpdateRequest passbookRequest =
                    buildRequest(userId, competencyId, competencyName, level, courseId, contentId);
            try {
                passbookService.updatePassbook(userId, passbookRequest);
            } catch (ApiException e) {
                // 7) duplicate: same competency + level + course already recorded
                if (ALREADY_EXISTS_MESSAGE.equals(e.getMessage())) {
                    return level(status(ALREADY_EXISTS, ALREADY_EXISTS_MESSAGE), competencyId, level);
                }
                throw e;
            }
            log.info("Passbook level added: userId={}, competencyId={}, level={}, courseId={}",
                    userId, competencyId, level, courseId);
            return level(status(ADDED, "Passbook entry added"), competencyId, level);
        } catch (RuntimeException e) {
            return failed(userId, request.getIdentifier(), "Passbook update failed: " + e.getMessage());
        }
    }

    /** Index of {@code contentId} among the course's depth-1 children, or null if not found. */
    @SuppressWarnings("unchecked")
    private static Integer findLevel(Map<String, Object> course, String contentId) {
        Object children = course.get("children");
        if (!(children instanceof List<?> list)) {
            return null;
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> rawChild)) {
                continue;
            }
            Map<String, Object> child = (Map<String, Object>) rawChild;
            if (contentId.equals(child.get("identifier"))
                    && child.get("depth") instanceof Number depth && depth.intValue() == 1
                    && child.get("index") instanceof Number index) {
                return index.intValue();
            }
        }
        return null;
    }

    /** First entry of {@code competencies_v1}, which the content service stores as a JSON string. */
    private static Map<String, Object> firstCompetency(Object competenciesV1) {
        if (competenciesV1 == null || String.valueOf(competenciesV1).isBlank()) {
            return null;
        }
        try {
            List<Map<String, Object>> list = MAPPER.readValue(String.valueOf(competenciesV1),
                    new TypeReference<List<Map<String, Object>>>() { });
            return list.isEmpty() ? null : list.get(0);
        } catch (Exception e) {
            log.warn("Unparseable competencies_v1: {}", competenciesV1);
            return null;
        }
    }

    private static PassbookUpdateRequest buildRequest(String userId, String competencyId, String competencyName,
                                                      int level, String courseId, String contentId) {
        Map<String, Object> acquiredParams = new LinkedHashMap<>();
        acquiredParams.put("competencyName", competencyName);
        acquiredParams.put("courseId", courseId);
        acquiredParams.put("ResourseId", contentId); // key spelled as in existing passbook rows

        AcquiredDetail acquired = new AcquiredDetail();
        acquired.setAcquiredChannel(ACQUIRED_CHANNEL);
        acquired.setCompetencyLevelId(String.valueOf(level));
        acquired.setAdditionalParams(acquiredParams); // effectiveDate left null → passbook defaults to now

        CompetencyDetail detail = new CompetencyDetail();
        detail.setCompetencyId(competencyId);
        detail.setAdditionalParams(Map.of("competencyName", competencyName));
        detail.setAcquiredDetails(acquired);

        return new PassbookUpdateRequest(
                new PassbookUpdateRequest.Payload(userId, TYPE_NAME, List.of(detail)));
    }

    private static Map<String, Object> status(String status, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("message", message);
        return out;
    }

    private static Map<String, Object> level(Map<String, Object> out, String competencyId, int level) {
        out.put("competencyId", competencyId);
        out.put("competencyLevelId", String.valueOf(level));
        return out;
    }

    private static Map<String, Object> failed(String userId, String contentId, String message) {
        log.warn("Competency passbook not updated: userId={}, contentId={}: {}", userId, contentId, message);
        return status(FAILED, message);
    }
}
