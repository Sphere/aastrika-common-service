package org.aastrika.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@code parseCompetenciesV1}: the hierarchy returns {@code competencies_v1} either as a
 * stringified JSON array or as a JSON array. Hierarchy JSON is read into a Map the way RestTemplate does,
 * so the value reaches the parser with the same Java type as in production (String or ArrayList).
 */
class CompetencyPassbookServiceImplTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Map<String, Object> ENTRY_119 =
            Map.of("competencyName", "Effective counselling", "competencyId", "119", "level", "1");

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> parse(Object competenciesV1) {
        return (List<Map<String, Object>>) ReflectionTestUtils.invokeMethod(
                CompetencyPassbookServiceImpl.class, "parseCompetenciesV1", competenciesV1);
    }

    /** competencies_v1 value as RestTemplate would hand it over from a hierarchy response body. */
    private static Object fromHierarchy(String hierarchyJson) throws Exception {
        return MAPPER.readValue(hierarchyJson, Map.class).get("competencies_v1");
    }

    @Test
    void stringifiedArray_isParsed() throws Exception {
        Object value = fromHierarchy("{\"competencies_v1\":"
                + "\"[{\\\"competencyName\\\":\\\"Effective counselling\\\",\\\"competencyId\\\":\\\"119\\\",\\\"level\\\":\\\"1\\\"}]\"}");

        assertThat(value).isInstanceOf(String.class);
        assertThat(parse(value)).containsExactly(ENTRY_119);
    }

    @Test
    void arrayObject_isParsed() throws Exception {
        Object value = fromHierarchy("{\"competencies_v1\":"
                + "[{\"competencyName\":\"Effective counselling\",\"competencyId\":\"119\",\"level\":\"1\"}]}");

        assertThat(value).isInstanceOf(List.class);
        assertThat(parse(value)).containsExactly(ENTRY_119);
    }

    @Test
    void arrayObject_multipleLevels_keepsAllInOrder() throws Exception {
        Object value = fromHierarchy("{\"competencies_v1\":["
                + "{\"competencyId\":\"222\",\"level\":\"3\"},"
                + "{\"competencyId\":\"222\",\"level\":\"4\"},"
                + "{\"competencyId\":\"222\",\"level\":\"5\"}]}");

        assertThat(parse(value)).extracting(e -> e.get("level")).containsExactly("3", "4", "5");
    }

    @Test
    void stringifiedAndArray_numericValues_areKept() throws Exception {
        Object asString = fromHierarchy("{\"competencies_v1\":\"[{\\\"competencyId\\\":117,\\\"level\\\":2}]\"}");
        Object asArray = fromHierarchy("{\"competencies_v1\":[{\"competencyId\":117,\"level\":2}]}");

        assertThat(parse(asString)).containsExactly(Map.of("competencyId", 117, "level", 2));
        assertThat(parse(asArray)).containsExactly(Map.of("competencyId", 117, "level", 2));
    }

    @Test
    void nullBlankOrEmpty_givesEmptyList() {
        assertThat(parse(null)).isEmpty();
        assertThat(parse("")).isEmpty();
        assertThat(parse("   ")).isEmpty();
        assertThat(parse("[]")).isEmpty();
        assertThat(parse(List.of())).isEmpty();
    }

    @Test
    void invalidJsonString_givesEmptyList() {
        assertThat(parse("not json")).isEmpty();
        assertThat(parse("{\"competencyId\":\"119\"}")).isEmpty(); // single object is not a supported shape
    }

    @Test
    void unexpectedType_givesEmptyList() {
        assertThat(parse(42)).isEmpty();
        assertThat(parse(Map.of("competencyId", "119"))).isEmpty();
    }

    @Test
    void arrayWithNonObjectElement_givesEmptyList() {
        assertThat(parse(List.of("abc"))).isEmpty();
    }
}
