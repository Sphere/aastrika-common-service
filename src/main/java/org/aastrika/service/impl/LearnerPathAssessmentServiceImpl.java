package org.aastrika.service.impl;

import java.util.List;
import java.util.Map;

import org.aastrika.client.ContentClient;
import org.aastrika.config.CompetencyPassbookAsyncConfig;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.service.LearnerPathAssessmentService;
import org.aastrika.service.LearnerPathService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * One {@code asha_learnerpath} row per assessment submit, written through
 * {@link LearnerPathService#insertOrUpdate} (so attemptcount = stored count + 1).
 * <ul>
 *   <li>{@code competency: true} course: contentType {@code selfAssessment}, level = the assessment's
 *       {@code index} among the course's top-level children;</li>
 *   <li>any other course: contentType {@code course}, level from the entry.</li>
 * </ul>
 * Both use the first {@code competencies_v1} entry's competencyId (the row key holds one row per
 * assessment; the other competencies of a course reach the read through the passbook).
 * Passed (score >= pass percentage) → 100 / Pass; otherwise score / Fail.
 * Needs courseId and batchId (key columns); without them nothing is written. Runs asynchronously,
 * every outcome is logged and nothing is thrown back to the submit.
 */
@Service
@Slf4j
public class LearnerPathAssessmentServiceImpl implements LearnerPathAssessmentService {

    private static final String SELF_ASSESSMENT = "selfAssessment";
    private static final String COURSE = "course";

    private final ContentClient contentClient;
    private final LearnerPathService learnerPathService;
    private final double defaultPassPercentage;

    public LearnerPathAssessmentServiceImpl(ContentClient contentClient, LearnerPathService learnerPathService,
                                            @Value("${assessment.default-pass-percentage:60}") double defaultPassPercentage) {
        this.contentClient = contentClient;
        this.learnerPathService = learnerPathService;
        this.defaultPassPercentage = defaultPassPercentage;
    }

    @Override
    @Async(CompetencyPassbookAsyncConfig.EXECUTOR)
    public void recordCompetencyLearnerPath(String userId, AssessmentSubmitRequest request, Map<String, Object> score) {
        try {
            log.info("Learner path outcome: userId={}, contentId={}, courseId={}, batchId={}: {}", userId,
                    request.getIdentifier(), request.getCourseId(), request.getBatchId(),
                    writeLearnerPath(userId, request, score));
        } catch (RuntimeException e) {
            log.warn("Learner path not updated: userId={}, contentId={}, courseId={}: {}",
                    userId, request.getIdentifier(), request.getCourseId(), e.getMessage());
        }
    }

    private String writeLearnerPath(String userId, AssessmentSubmitRequest request, Map<String, Object> score) {
        String courseId = request.getCourseId();
        String batchId = request.getBatchId();
        String contentId = request.getIdentifier();
        if (isBlank(courseId) || isBlank(batchId)) {
            return "SKIPPED: courseId and batchId are required for a learner path row";
        }

        Map<String, Object> hierarchyContent = contentClient.getHierarchyContent(courseId);
        if (hierarchyContent == null) {
            return "SKIPPED: course hierarchy not found for " + courseId;
        }
        List<Map<String, Object>> competenciesV1 =
                CompetencyPassbookServiceImpl.parseCompetenciesV1(hierarchyContent.get("competencies_v1"));
        if (competenciesV1.isEmpty() || competenciesV1.get(0).get("competencyId") == null) {
            return "SKIPPED: competencies_v1 missing on course " + courseId;
        }
        Map<String, Object> competencyV1 = competenciesV1.get(0);

        boolean selfAssessment = Boolean.TRUE.equals(hierarchyContent.get("competency"));
        Integer level = selfAssessment
                ? CompetencyPassbookServiceImpl.findSelfAssessmentLevel(hierarchyContent, contentId)
                : toLevel(competencyV1.get("level"));
        if (level == null) {
            return "SKIPPED: no competency level for " + contentId + " in course " + courseId;
        }

        LearnerPathDto learnerPath = new LearnerPathDto();
        learnerPath.setUserid(userId);
        learnerPath.setCourseid(courseId);
        learnerPath.setBatchid(batchId);
        learnerPath.setContentid(contentId);
        learnerPath.setCompetencyid(String.valueOf(competencyV1.get("competencyId")));
        learnerPath.setcompetencylevel(level);
        learnerPath.setContentType(selfAssessment ? SELF_ASSESSMENT : COURSE);

        double scorePercent = score.get("result") instanceof Number number ? number.doubleValue() : 0d;
        double passPercentage = request.getPassPercentage() == null
                ? defaultPassPercentage : request.getPassPercentage();
        if (scorePercent >= passPercentage) {
            learnerPath.setCompletionpercentage(100); // also sets Pass and stamps lastCompletedTime
        } else {
            learnerPath.setCompletionpercentage(scorePercent); // passFailStatus stays the default "Fail"
        }

        LearnerPathDto saved = learnerPathService.insertOrUpdate(learnerPath);
        return "SAVED: " + saved.getContentType() + " competencyId=" + saved.getCompetencyid()
                + " level=" + saved.getcompetencylevel() + " " + saved.getPassFailStatus()
                + " attemptcount=" + saved.getAttemptcount();
    }

    /** competencies_v1 level as a number; it may arrive as a number or a numeric string. */
    private static Integer toLevel(Object level) {
        if (level instanceof Number number) {
            return number.intValue();
        }
        try {
            return level == null ? null : Integer.parseInt(String.valueOf(level).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
