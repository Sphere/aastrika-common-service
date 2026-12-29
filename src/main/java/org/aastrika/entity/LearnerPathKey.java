package org.aastrika.entity;

import java.io.Serializable;

import org.springframework.data.cassandra.core.cql.Ordering;
import org.springframework.data.cassandra.core.cql.PrimaryKeyType;
import org.springframework.data.cassandra.core.mapping.PrimaryKeyClass;
import org.springframework.data.cassandra.core.mapping.PrimaryKeyColumn;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Composite primary key for {@link LearnerPath} ({@code sunbird.asha_learnerpath}): partition key
 * {@code userid} + clustering columns {@code courseid, batchid, contentid} (all ascending), as in the
 * stage table. (The sb-cb-ext entity declared only {@code userid}; the table's real key is this one.)
 */
@PrimaryKeyClass
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LearnerPathKey implements Serializable {

    @PrimaryKeyColumn(name = "userid", ordinal = 0, type = PrimaryKeyType.PARTITIONED)
    private String userId;

    @PrimaryKeyColumn(name = "courseid", ordinal = 1, type = PrimaryKeyType.CLUSTERED, ordering = Ordering.ASCENDING)
    private String courseId;

    @PrimaryKeyColumn(name = "batchid", ordinal = 2, type = PrimaryKeyType.CLUSTERED, ordering = Ordering.ASCENDING)
    private String batchId;

    @PrimaryKeyColumn(name = "contentid", ordinal = 3, type = PrimaryKeyType.CLUSTERED, ordering = Ordering.ASCENDING)
    private String contentId;
}
