package org.aastrika.service;

import java.util.Map;

import org.aastrika.dto.request.AssessmentSubmitRequest;

/** Learner path row for an assessment submit; async, the outcome is logged and never thrown. */
public interface LearnerPathAssessmentService {

    void recordCompetencyLearnerPath(String userId, AssessmentSubmitRequest request, Map<String, Object> score);
}
