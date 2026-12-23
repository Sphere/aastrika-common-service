package org.aastrika.controller;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.service.LearnerPathService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HTTP-layer tests for {@code POST /learnerpath} validation: the four key columns are required, a
 * missing one is a 400 in the service-wide {@code AppResponse} error envelope, and a valid body still
 * returns the raw saved object (no envelope).
 */
@WebMvcTest(LearnerPathController.class)
class LearnerPathControllerTest {

    private static final String VALID_BODY = "{\"userid\":\"u1\",\"courseid\":\"c1\",\"batchid\":\"b1\","
            + "\"contentid\":\"ct1\",\"competencyid\":\"222\",\"competencylevel\":3}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LearnerPathService learnerPathService;

    @Test
    void post_validBody_returns200WithRawSavedObject() throws Exception {
        when(learnerPathService.insertOrUpdate(any())).thenAnswer(call -> call.getArgument(0, LearnerPathDto.class));

        mockMvc.perform(post("/learnerpath").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userid").value("u1"))
                .andExpect(jsonPath("$.courseid").value("c1"))
                .andExpect(jsonPath("$.responseCode").doesNotExist());
    }

    @Test
    void post_missingCourseid_returns400InErrorEnvelope_andSkipsService() throws Exception {
        String body = "{\"userid\":\"u1\",\"batchid\":\"b1\",\"contentid\":\"ct1\"}";

        mockMvc.perform(post("/learnerpath").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.responseCode").value("Bad Request"))
                .andExpect(jsonPath("$.params.status").value("Bad Request"))
                .andExpect(jsonPath("$.params.errmsg").value("courseid: is required"));

        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @ParameterizedTest
    @CsvSource({"userid,u1", "batchid,b1", "contentid,ct1"})
    void post_blankKeyColumn_returns400(String field, String value) throws Exception {
        String body = VALID_BODY.replace("\"" + field + "\":\"" + value + "\"", "\"" + field + "\":\" \"");

        mockMvc.perform(post("/learnerpath").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.errmsg").value(field + ": is required"));

        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void post_emptyBody_listsAllFourMissingKeys() throws Exception {
        // the shared handler does not sort the field errors, so check each one
        mockMvc.perform(post("/learnerpath").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.errmsg").value(allOf(containsString("userid: is required"),
                        containsString("courseid: is required"), containsString("batchid: is required"),
                        containsString("contentid: is required"))));
    }
}
