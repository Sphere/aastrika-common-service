package org.aastrika.service;

import java.util.Map;

import org.aastrika.dto.request.AssessmentSubmitRequest;

/**
 * Saves one row per submitted attempt in {@code sunbird_courses.user_assessment_info}. This insert
 * used to be made by the UI proxy after calling submit; it never throws, so the submit is never affected.
 */
public interface AssessmentInfoService {

    /**
     * @param userId  the learner who submitted the assessment
     * @param request the submit request ({@code identifier} = assessment, {@code courseId}, {@code passPercentage},
     *                {@code questions} with the learner's answers)
     * @param score   the submit's score summary ({@code result, correct, inCorrect, blank, total})
     */
    void save(String userId, AssessmentSubmitRequest request, Map<String, Object> score);
}
