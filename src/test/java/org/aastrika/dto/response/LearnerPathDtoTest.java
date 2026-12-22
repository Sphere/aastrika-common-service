package org.aastrika.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * JSON contract of {@link LearnerPathDto} against sb-cb-ext: names, order and date format must match
 * what {@code GET /learnerpath} returned on stage. The mapper is built like Spring Boot's (JavaTimeModule,
 * dates as ISO strings, unknown properties ignored).
 */
class LearnerPathDtoTest {

    // Spring Boot's auto-configured mapper also turns off WRITE_DATES_AS_TIMESTAMPS (the plain builder does not)
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    @Test
    void storedRow_serializesExactlyLikeSbCbExt() throws Exception {
        LearnerPathDto row = LearnerPathDto.stored("6cf0d332-daf1-4fdc-8c3d-1511631af479",
                "do_1143718768788275201363", "0143720037398036486", "do_1143718768980049921364",
                "223", 1, 0.0,
                LocalDateTime.parse("2026-11-23T06:56:48.970"), LocalDateTime.parse("2026-11-23T06:56:48.970"), null,
                "selfAssessment", "Fail", 1);

        // copied from a stage sb-cb-ext GET /learnerpath response
        assertThat(mapper.writeValueAsString(row)).isEqualTo("{\"userid\":\"6cf0d332-daf1-4fdc-8c3d-1511631af479\","
                + "\"courseid\":\"do_1143718768788275201363\",\"batchid\":\"0143720037398036486\","
                + "\"contentid\":\"do_1143718768980049921364\",\"competencyid\":\"223\",\"competencylevel\":1,"
                + "\"completionpercentage\":0.0,\"datetime\":\"2026-11-23T06:56:48.97\",\"attemptcount\":1,"
                + "\"contentType\":\"selfAssessment\",\"lastAccessTime\":\"2026-11-23T06:56:48.97\","
                + "\"lastCompletedTime\":null,\"passFailStatus\":\"Fail\"}");
    }

    @Test
    void storedRow_keepsValuesWithoutSetterSideEffects() {
        LearnerPathDto row = LearnerPathDto.stored("u", "c", "b", "ct", "1", 2, 100.0, null, null, null,
                "course", "Fail", 0);

        // setCompletionpercentage(100) would have made it Pass; a stored row keeps what the table has
        assertThat(row.getPassFailStatus()).isEqualTo("Fail");
        assertThat(row.getLastCompletedTime()).isNull();
    }

    @Test
    void requestBody_readsSameNames_andCompletion100MarksPass() throws Exception {
        String body = "{\"userid\":\"u1\",\"courseid\":\"c1\",\"batchid\":\"b1\",\"contentid\":\"ct1\","
                + "\"competencyid\":\"222\",\"competencylevel\":3,\"completionpercentage\":100,"
                + "\"contentType\":\"selfAssessment\",\"attemptcount\":2,\"lastCompletedTime\":\"2020-01-01T00:00:00\"}";

        LearnerPathDto dto = mapper.readValue(body, LearnerPathDto.class);

        assertThat(dto.getUserid()).isEqualTo("u1");
        assertThat(dto.getcompetencylevel()).isEqualTo(3);
        assertThat(dto.getContentType()).isEqualTo("selfAssessment");
        assertThat(dto.getAttemptcount()).isEqualTo(2);
        assertThat(dto.getPassFailStatus()).isEqualTo("Pass");
        // no setter for lastCompletedTime: the body's value is ignored, completion 100 stamped "now"
        assertThat(dto.getLastCompletedTime()).isAfter(LocalDateTime.parse("2020-01-02T00:00:00"));
    }

    @Test
    void datetime_isSetOnlyOnce() {
        LearnerPathDto dto = new LearnerPathDto();
        dto.setDatetime(LocalDateTime.parse("2026-01-01T10:00:00"));
        dto.setDatetime(LocalDateTime.parse("2026-02-01T10:00:00"));

        assertThat(dto.getDatetime()).isEqualTo(LocalDateTime.parse("2026-01-01T10:00:00"));
    }
}
