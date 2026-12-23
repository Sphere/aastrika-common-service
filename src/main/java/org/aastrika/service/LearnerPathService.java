package org.aastrika.service;

import java.util.List;

import org.aastrika.dto.response.LearnerPathDto;

/**
 * Learner path, migrated from sb-cb-ext {@code org.sunbird.learnerPath} (same JSON contract, with the
 * source's quirks fixed — see {@code LearnerPathServiceImpl}). Rows live in {@code sunbird.asha_learnerpath};
 * the read also adds the user's {@code user_passbook_v2} entries as completed items.
 */
public interface LearnerPathService {

    /**
     * Upserts one {@code asha_learnerpath} row: {@code datetime} set if missing, {@code lastAccessTime}
     * set to now, {@code attemptcount} = the stored count + 1 (1 for a new row). Returns the same object
     * as saved.
     */
    LearnerPathDto insertOrUpdate(LearnerPathDto learnerPath);

    /**
     * The user's learner-path rows plus their passbook entries (each as a 100% / Pass item), optionally
     * for one course. Learner-path rows come first, then the passbook items; a passbook item with the
     * same courseid + competencyid + competencylevel as a row is dropped (the row wins, even when it
     * shows Fail). Empty when there are none.
     */
    List<LearnerPathDto> getLearnerPath(String userId, String courseId);
}
