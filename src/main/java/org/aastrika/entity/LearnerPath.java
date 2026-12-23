package org.aastrika.entity;

import java.time.Instant;

import org.springframework.data.cassandra.core.mapping.Column;
import org.springframework.data.cassandra.core.mapping.PrimaryKey;
import org.springframework.data.cassandra.core.mapping.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Maps {@code asha_learnerpath} in the session's keyspace ({@code sunbird}), migrated from sb-cb-ext
 * {@code org.sunbird.learnerPath}. The composite primary key lives in {@link LearnerPathKey}.
 *
 * <p>Timestamps are {@link Instant}s; the service converts them to and from the API's zone-less
 * {@code LocalDateTime} in UTC, the zone the sb-cb-ext pod ran in. Numbers are wrappers so a null
 * column reads as null instead of failing; the service turns null into 0 like sb-cb-ext's primitives.
 * The table's {@code progress} column is not mapped (sb-cb-ext never read or wrote it).
 */
@Table("asha_learnerpath")
@Getter
@Setter
@NoArgsConstructor
public class LearnerPath {

    @PrimaryKey
    private LearnerPathKey key;

    @Column("competencyid")
    private String competencyId;

    @Column("competencylevel")
    private Integer competencyLevel;

    @Column("completionpercentage")
    private Double completionPercentage;

    @Column("datetime")
    private Instant datetime;

    @Column("last_access_time")
    private Instant lastAccessTime;

    @Column("last_completed_time")
    private Instant lastCompletedTime;

    @Column("content_type")
    private String contentType;

    @Column("pass_fail_status")
    private String passFailStatus;

    @Column("attemptcount")
    private Integer attemptCount;
}
