package org.aastrika.service;

import java.util.List;

import org.aastrika.dto.response.LearnerPathDto;

/**
 * Learner path, migrated as-is from sb-cb-ext {@code org.sunbird.learnerPath} (same behaviour, same
 * JSON contract). Rows live in {@code sunbird.asha_learnerpath}; the read also adds the user's
 * {@code user_passbook_v2} entries as completed items.
 */
public interface LearnerPathService {

    /**
     * Upserts one {@code asha_learnerpath} row: {@code datetime} set if missing, {@code lastAccessTime}
     * set to now, {@code attemptcount} = the body's value + 1. Returns the same object as saved.
     */
    LearnerPathDto insertOrUpdate(LearnerPathDto learnerPath);

    /**
     * The user's learner-path rows plus their passbook entries (each as a 100% / Pass item), optionally
     * for one course. Unordered, as in sb-cb-ext (merged through a HashSet). Empty when there are none.
     */
    List<LearnerPathDto> getLearnerPath(String userId, String courseId);
}
