package org.aastrika.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.aastrika.client.ContentClient;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.service.LearnerPathService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Learner path row written on assessment submit (run synchronously here; @Async is a proxy concern). */
class LearnerPathAssessmentServiceImplTest {

    private static final String USER = "user-1";
    private static final String COURSE = "do_course_1";
    private static final String BATCH = "batch-1";
    private static final String ASSESSMENT = "do_assessment_2";

    private final ContentClient contentClient = mock(ContentClient.class);
    private final LearnerPathService learnerPathService = mock(LearnerPathService.class);
    private final LearnerPathAssessmentServiceImpl service =
            new LearnerPathAssessmentServiceImpl(contentClient, learnerPathService, 60);

    private static AssessmentSubmitRequest request(String courseId, String batchId, Double passPercentage) {
        AssessmentSubmitRequest request = new AssessmentSubmitRequest();
        request.setIdentifier(ASSESSMENT);
        request.setCourseId(courseId);
        request.setBatchId(batchId);
        request.setPassPercentage(passPercentage);
        return request;
    }

    private static Map<String, Object> score(double result) {
        return Map.of("result", result);
    }

    private static Map<String, Object> selfAssessmentCourse() {
        Map<String, Object> hierarchy = new HashMap<>();
        hierarchy.put("competency", true);
        hierarchy.put("children", List.of(
                Map.of("identifier", "do_assessment_1", "index", 1),
                Map.of("identifier", ASSESSMENT, "index", 2)));
        hierarchy.put("competencies_v1", List.of(Map.of("competencyId", "223", "competencyName", "x")));
        return hierarchy;
    }

    private static Map<String, Object> normalCourse(Object firstLevel) {
        Map<String, Object> hierarchy = new HashMap<>();
        hierarchy.put("competencies_v1", List.of(
                Map.of("competencyId", "119", "level", firstLevel),
                Map.of("competencyId", "224", "level", 3)));
        return hierarchy;
    }

    private LearnerPathDto savedRow() {
        ArgumentCaptor<LearnerPathDto> captor = ArgumentCaptor.forClass(LearnerPathDto.class);
        verify(learnerPathService).insertOrUpdate(captor.capture());
        return captor.getValue();
    }

    private void insertOrUpdateReturnsItsArgument() {
        when(learnerPathService.insertOrUpdate(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void selfAssessmentCourse_pass_writesSelfAssessmentRowAtChildIndex() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(selfAssessmentCourse());
        insertOrUpdateReturnsItsArgument();

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, null), score(80));

        LearnerPathDto row = savedRow();
        assertThat(row.getUserid()).isEqualTo(USER);
        assertThat(row.getCourseid()).isEqualTo(COURSE);
        assertThat(row.getBatchid()).isEqualTo(BATCH);
        assertThat(row.getContentid()).isEqualTo(ASSESSMENT);
        assertThat(row.getContentType()).isEqualTo("selfAssessment");
        assertThat(row.getCompetencyid()).isEqualTo("223");
        assertThat(row.getcompetencylevel()).isEqualTo(2);
        assertThat(row.getCompletionpercentage()).isEqualTo(100d);
        assertThat(row.getPassFailStatus()).isEqualTo("Pass");
        assertThat(row.getLastCompletedTime()).isNotNull();
    }

    @Test
    void normalCourse_fail_writesCourseRowFromFirstEntryWithScore() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(normalCourse(1));
        insertOrUpdateReturnsItsArgument();

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, 70d), score(45.5));

        LearnerPathDto row = savedRow();
        assertThat(row.getContentType()).isEqualTo("course");
        assertThat(row.getCompetencyid()).isEqualTo("119");
        assertThat(row.getcompetencylevel()).isEqualTo(1);
        assertThat(row.getCompletionpercentage()).isEqualTo(45.5);
        assertThat(row.getPassFailStatus()).isEqualTo("Fail");
        assertThat(row.getLastCompletedTime()).isNull();
    }

    @Test
    void scoreEqualToPassPercentage_isPass() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(normalCourse(1));
        insertOrUpdateReturnsItsArgument();

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, 70d), score(70));

        assertThat(savedRow().getPassFailStatus()).isEqualTo("Pass");
    }

    @Test
    void stringLevel_isParsed() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(normalCourse("2"));
        insertOrUpdateReturnsItsArgument();

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, null), score(90));

        assertThat(savedRow().getcompetencylevel()).isEqualTo(2);
    }

    @Test
    void missingBatchId_writesNothing() {
        service.recordCompetencyLearnerPath(USER, request(COURSE, null, null), score(90));

        verify(contentClient, never()).getHierarchyContent(anyString());
        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void missingCourseId_writesNothing() {
        service.recordCompetencyLearnerPath(USER, request(" ", BATCH, null), score(90));

        verify(contentClient, never()).getHierarchyContent(anyString());
        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void hierarchyNotFound_writesNothing() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(null);

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, null), score(90));

        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void emptyCompetenciesV1_writesNothing() {
        Map<String, Object> hierarchy = new HashMap<>();
        hierarchy.put("competencies_v1", List.of());
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(hierarchy);

        service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, null), score(90));

        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void assessmentNotTopLevelChild_writesNothing() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(selfAssessmentCourse());
        AssessmentSubmitRequest request = request(COURSE, BATCH, null);
        request.setIdentifier("do_other");

        service.recordCompetencyLearnerPath(USER, request, score(90));

        verify(learnerPathService, never()).insertOrUpdate(any());
    }

    @Test
    void writeFailure_isNotThrown() {
        when(contentClient.getHierarchyContent(COURSE)).thenReturn(normalCourse(1));
        when(learnerPathService.insertOrUpdate(any())).thenThrow(new IllegalStateException("cassandra down"));

        assertThatCode(() -> service.recordCompetencyLearnerPath(USER, request(COURSE, BATCH, null), score(90)))
                .doesNotThrowAnyException();
    }
}
