package org.aastrika.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aastrika.dao.CassandraDao;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Unit tests for the {@code user_assessment_info} row written on assessment submit. */
class AssessmentInfoServiceImplTest {

    private static final List<Map<String, Object>> QUESTIONS = List.of(Map.of(
            "questionId", "q1",
            "question", "Pick one",
            "options", List.of(Map.of("optionId", "o1", "isCorrect", true, "text", "Yes", "userSelected", false))));

    /** A failed attempt: the row must be written whatever the score. */
    private static final Map<String, Object> SCORE =
            Map.of("result", 25.0, "correct", 1, "inCorrect", 2, "blank", 1, "total", 4);

    private final CassandraDao cassandraDao = mock(CassandraDao.class);
    private final AssessmentInfoServiceImpl service =
            new AssessmentInfoServiceImpl(cassandraDao, "sunbird_courses", 60);

    private static AssessmentSubmitRequest request(Double passPercentage) {
        AssessmentSubmitRequest request = new AssessmentSubmitRequest();
        request.setIdentifier("do_assessment");
        request.setCourseId("do_course");
        request.setPassPercentage(passPercentage);
        request.setQuestions(QUESTIONS);
        return request;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> savedRows(int count) {
        ArgumentCaptor<Map<String, Object>> rows = ArgumentCaptor.forClass(Map.class);
        verify(cassandraDao, times(count)).insert(eq("sunbird_courses"), eq("user_assessment_info"), rows.capture());
        return rows.getAllValues();
    }

    @Test
    void failedAttempt_isSavedWithAllColumns() throws Exception {
        service.save("user-1", request(80.0), SCORE);

        Map<String, Object> row = savedRows(1).get(0);
        assertThat(row).containsOnlyKeys("uuid", "userid", "assessmentid", "courseid", "correct", "incorrect",
                "blank", "total", "userpercentage", "passpercentage", "submissiontime", "userresponse");
        assertThat(row)
                .containsEntry("userid", "user-1")
                .containsEntry("assessmentid", "do_assessment")
                .containsEntry("courseid", "do_course")
                .containsEntry("correct", 1)
                .containsEntry("incorrect", 2)
                .containsEntry("blank", 1)
                .containsEntry("total", 4)
                .containsEntry("userpercentage", 25.0)
                .containsEntry("passpercentage", 80.0);
        assertThat(row.get("submissiontime")).isInstanceOf(Instant.class);
        // questions stored as received, including isCorrect and text
        assertThat(new ObjectMapper().readValue((String) row.get("userresponse"), List.class)).isEqualTo(QUESTIONS);
    }

    @Test
    void eachAttempt_getsItsOwnUuid() {
        service.save("user-1", request(80.0), SCORE);
        service.save("user-1", request(80.0), SCORE);

        List<Map<String, Object>> rows = savedRows(2);
        String first = (String) rows.get(0).get("uuid");
        assertThat(UUID.fromString(first)).hasToString(first);
        assertThat(rows.get(1).get("uuid")).isNotEqualTo(first);
    }

    @Test
    void passPercentage_missingUsesDefault_zeroIsKept() {
        service.save("user-1", request(null), SCORE);
        service.save("user-1", request(0.0), SCORE);

        assertThat(savedRows(2)).extracting(row -> row.get("passpercentage")).containsExactly(60.0, 0.0);
    }

    @Test
    void insertFailure_isNotThrown() {
        doThrow(new IllegalStateException("cassandra down")).when(cassandraDao).insert(any(), any(), any());

        assertThatCode(() -> service.save("user-1", request(80.0), SCORE)).doesNotThrowAnyException();
    }
}
