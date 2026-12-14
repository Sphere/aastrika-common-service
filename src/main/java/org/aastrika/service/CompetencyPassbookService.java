package org.aastrika.service;

import java.util.Map;

import org.aastrika.dto.request.AssessmentSubmitRequest;

/**
 * Records a competency level in the user's passbook when a competency-level assessment is passed.
 * Called once from assessment submit; it never throws, so the submit itself is never affected.
 */
public interface CompetencyPassbookService {

    /**
     * Resolves the competency and level of the submitted assessment from the course hierarchy and
     * adds a {@code selfAssessment} passbook entry for it. Just before the passbook write it also saves
     * the attempt row in {@code user_assessment_info}.
     *
     * @param userId  the learner who submitted the assessment
     * @param request the submit request ({@code identifier} = assessment, {@code courseId}, {@code passPercentage})
     * @param score   the learner's score summary (result %, correct, inCorrect, blank, total);
     *                the pass mark still comes from {@code request.passPercentage} (default 60)
     * @return {@code status} (ADDED, ALREADY_EXISTS, NOT_PASSED, NOT_APPLICABLE, FAILED) and {@code message}
     */
    Map<String, Object> recordLevel(String userId, AssessmentSubmitRequest request, Map<String, Object> score);
}
