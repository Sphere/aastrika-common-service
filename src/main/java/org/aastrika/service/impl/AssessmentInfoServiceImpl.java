package org.aastrika.service.impl;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.aastrika.config.CompetencyPassbookAsyncConfig;
import org.aastrika.dao.CassandraDao;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.aastrika.service.AssessmentInfoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

/**
 * Port of the UI proxy's {@code user_assessment_info} insert ({@code assessmentSubmitHelper.ts}).
 * Same columns and values, except {@code passpercentage}: the proxy stored the submit response's fixed
 * 60, this stores the request's real {@code passPercentage} (60 if missing).
 *
 * <p>The table lives in {@code sunbird_courses}, not the session's default keyspace, so it is written
 * through {@link CassandraDao} with a qualified name. Errors are logged, never thrown.
 */
@Service
@Slf4j
public class AssessmentInfoServiceImpl implements AssessmentInfoService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TABLE = "user_assessment_info";

    private final CassandraDao cassandraDao;
    private final String keyspace;
    private final double defaultPassPercentage;

    public AssessmentInfoServiceImpl(CassandraDao cassandraDao,
                                     @Value("${assessment.info.keyspace:sunbird_courses}") String keyspace,
                                     @Value("${assessment.default-pass-percentage:60}") double defaultPassPercentage) {
        this.cassandraDao = cassandraDao;
        this.keyspace = keyspace;
        this.defaultPassPercentage = defaultPassPercentage;
    }

    @Override
    @Async(CompetencyPassbookAsyncConfig.EXECUTOR)
    public void save(String userId, AssessmentSubmitRequest request, Map<String, Object> score) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            String uuid = UUID.randomUUID().toString();
            row.put("uuid", uuid);
            row.put("userid", userId);
            row.put("assessmentid", request.getIdentifier());
            row.put("courseid", request.getCourseId());
            row.put("correct", intOf(score.get("correct")));
            row.put("incorrect", intOf(score.get("inCorrect")));
            row.put("blank", intOf(score.get("blank")));
            row.put("total", intOf(score.get("total")));
            row.put("userpercentage", doubleOf(score.get("result")));
            row.put("passpercentage", request.getPassPercentage() == null
                    ? defaultPassPercentage : request.getPassPercentage());
            row.put("submissiontime", Instant.now());
            row.put("userresponse", MAPPER.writeValueAsString(request.getQuestions()));
            cassandraDao.insert(keyspace, TABLE, row);
            log.info("user_assessment_info saved: uuid={}, assessmentId={}, courseId={}",
                    uuid, request.getIdentifier(), request.getCourseId());
        } catch (Exception e) {
            log.warn("user_assessment_info not saved: userId={}, assessmentId={}: {}",
                    userId, request.getIdentifier(), e.getMessage());
        }
    }

    /** Column {@code int}: the driver needs an Integer, not another Number type. */
    private static Integer intOf(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    /** Column {@code double}: the driver needs a Double, not another Number type. */
    private static Double doubleOf(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }
}
