package org.aastrika.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.entity.LearnerPath;
import org.aastrika.entity.LearnerPathKey;
import org.aastrika.entity.UserPassbook;
import org.aastrika.entity.UserPassbookKey;
import org.aastrika.repository.LearnerPathRepository;
import org.aastrika.repository.UserPassbookRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Behaviour copied from sb-cb-ext's learner path services: read merge, passbook mapping, upsert. */
class LearnerPathServiceImplTest {

    private static final String USER = "user-1";
    private static final String COURSE = "do_course_1";

    private final LearnerPathRepository learnerPathRepository = mock(LearnerPathRepository.class);
    private final UserPassbookRepository userPassbookRepository = mock(UserPassbookRepository.class);
    private final LearnerPathServiceImpl service = new LearnerPathServiceImpl(learnerPathRepository, userPassbookRepository);

    private static LearnerPath row(String courseId, Instant datetime) {
        LearnerPath row = new LearnerPath();
        row.setKey(new LearnerPathKey(USER, courseId, "batch-1", "content-1"));
        row.setCompetencyId("223");
        row.setCompetencyLevel(1);
        row.setCompletionPercentage(0d);
        row.setDatetime(datetime);
        row.setContentType("selfAssessment");
        row.setPassFailStatus("Fail");
        row.setAttemptCount(1);
        return row;
    }

    private static UserPassbook passbook(String channel, String typeId, String contextId, Map<String, String> details) {
        return passbook(channel, typeId, contextId, details, Instant.now());
    }

    private static UserPassbook passbook(String channel, String typeId, String contextId, Map<String, String> details,
                                         Instant effectiveDate) {
        UserPassbook passbook = new UserPassbook();
        passbook.setKey(new UserPassbookKey(USER, "competency", channel, typeId, contextId, effectiveDate));
        passbook.setAcquiredDetails(details);
        return passbook;
    }

    @Test
    void read_allCourses_mergesRowsAndPassbookItems() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of(row(COURSE, null)));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "119", "1", Map.of("courseId", COURSE, "courseName", "x"))));

        List<LearnerPathDto> result = service.getLearnerPath(USER, null);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(LearnerPathDto::getContentType)
                .containsExactlyInAnyOrder("selfAssessment", "course");
    }

    @Test
    void read_storedTimestamps_areShownInUtc() {
        when(learnerPathRepository.findByKeyUserId(USER))
                .thenReturn(List.of(row(COURSE, Instant.parse("2026-11-23T06:56:48.970Z"))));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of());

        assertThat(service.getLearnerPath(USER, null).get(0).getDatetime())
                .isEqualTo(LocalDateTime.parse("2026-11-23T06:56:48.970"));
    }

    @Test
    void read_passbookItem_isMappedLikeSbCbExt() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "119", "1", Map.of("courseId", COURSE), Instant.parse("2026-11-20T09:15:30.123Z")),
                passbook("selfAssessment", "222", "3", Map.of("courseId", "do_other", "ResourseId", "do_res"))));

        List<LearnerPathDto> result = service.getLearnerPath(USER, null);

        LearnerPathDto course = result.stream().filter(i -> "course".equals(i.getContentType())).findFirst().orElseThrow();
        assertThat(course.getCompetencyid()).isEqualTo("119");
        assertThat(course.getcompetencylevel()).isEqualTo(1);
        assertThat(course.getCompletionpercentage()).isEqualTo(100d);
        assertThat(course.getPassFailStatus()).isEqualTo("Pass");
        // completion time = the passbook entry's effectivedate, in UTC
        assertThat(course.getLastCompletedTime()).isEqualTo(LocalDateTime.parse("2026-11-20T09:15:30.123"));
        assertThat(course.getCourseid()).isEqualTo(COURSE);
        assertThat(course.getContentid()).isEmpty(); // no ResourseId → ""

        LearnerPathDto self = result.stream().filter(i -> "selfAssessment".equals(i.getContentType())).findFirst().orElseThrow();
        assertThat(self.getContentid()).isEqualTo("do_res");
        assertThat(self.getcompetencylevel()).isEqualTo(3);
    }

    @Test
    void read_passbookItemCompletionTime_isStableAcrossReads() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "119", "1", Map.of("courseId", COURSE), Instant.parse("2026-11-20T09:15:30.123Z"))));

        LocalDateTime first = service.getLearnerPath(USER, null).get(0).getLastCompletedTime();
        LocalDateTime second = service.getLearnerPath(USER, null).get(0).getLastCompletedTime();

        assertThat(second).isEqualTo(first).isEqualTo(LocalDateTime.parse("2026-11-20T09:15:30.123"));
    }

    @Test
    void read_nonNumericContextid_skipsThatEntry_andKeepsTheRest() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "119", "1", Map.of("courseId", COURSE)),
                passbook("course", "120", "abc", Map.of("courseId", COURSE))));

        List<LearnerPathDto> result = service.getLearnerPath(USER, null);

        assertThat(result).extracting(LearnerPathDto::getCompetencyid).containsExactly("119");
    }

    @Test
    void read_onlyNonNumericContextid_returnsEmpty() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "120", "abc", Map.of("courseId", COURSE))));

        assertThat(service.getLearnerPath(USER, null)).isEmpty();
    }

    @Test
    void read_nullContextid_isSkipped() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "120", null, Map.of("courseId", COURSE))));

        assertThat(service.getLearnerPath(USER, null)).isEmpty();
    }

    @Test
    void read_oneCourse_filtersPassbookByAcquiredDetailsCourseId() {
        when(learnerPathRepository.findByKeyUserIdAndKeyCourseId(USER, COURSE)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "119", "1", Map.of("courseId", COURSE)),
                passbook("course", "120", "1", Map.of("courseId", "do_other")),
                passbook("course", "121", "1", null)));

        List<LearnerPathDto> result = service.getLearnerPath(USER, COURSE);

        assertThat(result).extracting(LearnerPathDto::getCompetencyid).containsExactly("119");
        verify(learnerPathRepository, never()).findByKeyUserId(any());
    }

    @Test
    void read_passbookItemMatchingARow_isDeduplicated_rowWinsEvenWhenFail() {
        // row: course COURSE, competency 223, level 1, Fail; the passbook says that level was passed
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of(row(COURSE, null)));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("selfAssessment", "223", "1", Map.of("courseId", COURSE, "ResourseId", "content-1"))));

        List<LearnerPathDto> result = service.getLearnerPath(USER, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getPassFailStatus()).isEqualTo("Fail");
        assertThat(result.get(0).getBatchid()).isEqualTo("batch-1"); // the learner-path row, not the passbook item
    }

    @Test
    void read_order_isRowsInRepositoryOrder_thenPassbookItems() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of(row("do_a", null), row("do_b", null)));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "300", "1", Map.of("courseId", "do_c")),
                passbook("course", "301", "1", Map.of("courseId", "do_d"))));

        assertThat(service.getLearnerPath(USER, null)).extracting(LearnerPathDto::getCourseid)
                .containsExactly("do_a", "do_b", "do_c", "do_d");
    }

    @Test
    void read_oneCourse_dropsPassbookItemCoveredByARow() {
        when(learnerPathRepository.findByKeyUserIdAndKeyCourseId(USER, COURSE)).thenReturn(List.of(row(COURSE, null)));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("course", "223", "1", Map.of("courseId", COURSE)),   // same key as the row
                passbook("course", "223", "2", Map.of("courseId", COURSE)))); // next level, kept

        assertThat(service.getLearnerPath(USER, COURSE)).extracting(LearnerPathDto::getcompetencylevel)
                .containsExactly(1, 2);
    }

    @Test
    void read_passbookItemsNotMatchingARow_areKept() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of(row(COURSE, null)));
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of(
                passbook("selfAssessment", "223", "2", Map.of("courseId", COURSE)),      // other level
                passbook("course", "224", "1", Map.of("courseId", COURSE)),              // other competency
                passbook("course", "223", "1", Map.of("courseId", "do_other"))));        // other course

        assertThat(service.getLearnerPath(USER, null)).hasSize(4);
    }

    @Test
    void read_nothing_returnsEmpty() {
        when(learnerPathRepository.findByKeyUserId(USER)).thenReturn(List.of());
        when(userPassbookRepository.findByKeyUserId(USER)).thenReturn(List.of());

        assertThat(service.getLearnerPath(USER, null)).isEmpty();
    }

    private static LearnerPathDto body() {
        LearnerPathDto body = new LearnerPathDto();
        body.setUserid(USER);
        body.setCourseid(COURSE);
        body.setBatchid("batch-1");
        body.setContentid("content-1");
        return body;
    }

    private LearnerPath savedRow() {
        ArgumentCaptor<LearnerPath> captor = ArgumentCaptor.forClass(LearnerPath.class);
        verify(learnerPathRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void upsert_newRow_setsTimes_startsAttemptAtOne_ignoringRequestCount_andSavesKey() {
        LearnerPathDto body = body();
        body.setAttemptcount(4);

        LearnerPathDto saved = service.insertOrUpdate(body);

        assertThat(saved).isSameAs(body);
        assertThat(saved.getDatetime()).isNotNull();
        assertThat(saved.getLastAccessTime()).isNotNull();
        assertThat(saved.getLastCompletedTime()).isNull();
        assertThat(saved.getAttemptcount()).isEqualTo(1);

        verify(learnerPathRepository).findById(new LearnerPathKey(USER, COURSE, "batch-1", "content-1"));
        LearnerPath row = savedRow();
        assertThat(row.getKey()).isEqualTo(new LearnerPathKey(USER, COURSE, "batch-1", "content-1"));
        assertThat(row.getAttemptCount()).isEqualTo(1);
        assertThat(row.getPassFailStatus()).isEqualTo("Fail");
        // the zone-less "now" is UTC wall clock, stored as the same instant
        assertThat(row.getLastAccessTime()).isEqualTo(saved.getLastAccessTime().toInstant(java.time.ZoneOffset.UTC));
    }

    @Test
    void upsert_keepsGivenDatetime() {
        LearnerPathDto body = new LearnerPathDto();
        body.setUserid(USER);
        body.setCourseid(COURSE);
        body.setBatchid("b");
        body.setContentid("c");
        body.setDatetime(LocalDateTime.parse("2026-01-01T10:00:00"));

        service.insertOrUpdate(body);

        ArgumentCaptor<LearnerPath> captor = ArgumentCaptor.forClass(LearnerPath.class);
        verify(learnerPathRepository).save(captor.capture());
        assertThat(captor.getValue().getDatetime()).isEqualTo(Instant.parse("2026-01-01T10:00:00Z"));
        verify(learnerPathRepository, never()).findByKeyUserId(any());
    }

    @Test
    void upsert_existingRow_attemptIsStoredCountPlusOne() {
        LearnerPath stored = row(COURSE, null);
        stored.setAttemptCount(3);
        when(learnerPathRepository.findById(stored.getKey())).thenReturn(Optional.of(stored));
        LearnerPathDto body = body();
        body.setAttemptcount(0);

        LearnerPathDto saved = service.insertOrUpdate(body);

        assertThat(saved.getAttemptcount()).isEqualTo(4);
        assertThat(savedRow().getAttemptCount()).isEqualTo(4);
    }

    @Test
    void upsert_existingRowWithNullCount_startsAtOne() {
        LearnerPath stored = row(COURSE, null);
        stored.setAttemptCount(null);
        when(learnerPathRepository.findById(stored.getKey())).thenReturn(Optional.of(stored));

        assertThat(service.insertOrUpdate(body()).getAttemptcount()).isEqualTo(1);
    }

}
