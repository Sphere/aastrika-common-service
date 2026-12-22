package org.aastrika.repository;

import java.util.List;

import org.aastrika.entity.LearnerPath;
import org.aastrika.entity.LearnerPathKey;
import org.springframework.data.cassandra.repository.CassandraRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data Cassandra repository for {@code asha_learnerpath}. Both reads are single-partition
 * queries on the key (no ALLOW FILTERING).
 */
@Repository
public interface LearnerPathRepository extends CassandraRepository<LearnerPath, LearnerPathKey> {

    /** All learner-path rows of a user (partition key {@code userid}). */
    List<LearnerPath> findByKeyUserId(String userId);

    /** A user's rows for one course (partition key + first clustering column {@code courseid}). */
    List<LearnerPath> findByKeyUserIdAndKeyCourseId(String userId, String courseId);
}
