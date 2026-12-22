package org.aastrika.service;

import java.util.Map;

import org.aastrika.dto.request.AssessmentSubmitRequest;

/**
 * Records competency levels in the user's passbook when an assessment in a course is passed.
 * Called once from assessment submit, asynchronously; it never throws, so the submit itself is never affected.
 */
public interface CompetencyPassbookService {

    /**
     * Reads the course hierarchy and adds passbook entries: one {@code selfAssessment} entry for a
     * {@code competency: true} course (level = the assessment's index), otherwise one {@code course}
     * entry per competency + level in {@code competencies_v1}.
     *
     * @param userId  the learner who submitted the assessment
     * @param request the submit request ({@code identifier} = assessment, {@code courseId}, {@code passPercentage})
     * @param score   the learner's score summary (result %, correct, inCorrect, blank, total);
     *                the pass mark still comes from {@code request.passPercentage} (default 60)
     * Runs asynchronously; the outcome (ADDED, ALREADY_EXISTS, NOT_PASSED, NOT_APPLICABLE, FAILED) is logged,
     * not returned.
     */
    void recordCompetencyPassbook(String userId, AssessmentSubmitRequest request, Map<String, Object> score);
}
