package org.aastrika.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.aastrika.dto.request.AcquiredDetail;
import org.aastrika.dto.request.CompetencyDetail;
import org.aastrika.dto.request.PassbookUpdateRequest;
import org.aastrika.entity.UserPassbook;
import org.aastrika.repository.UserPassbookRepository;
import org.aastrika.service.RegistryCompetencyCertificateTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Date handling on passbook update must match sb-cb-ext (JVM in UTC), so rows written by either
 * service line up: zone-less effectiveDate is UTC, createdDate is UTC with milliseconds.
 */
class PassbookServiceImplTest {

    private static final String TARGET_USER = "target-user";
    private static final String ACTING_USER = "acting-user";

    private UserPassbookRepository repository;
    private RegistryCompetencyCertificateTask registryTask;
    private PassbookServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(UserPassbookRepository.class);
        when(repository.findByKeyUserIdAndKeyTypeName(anyString(), anyString())).thenReturn(List.of());
        registryTask = mock(RegistryCompetencyCertificateTask.class);
        service = new PassbookServiceImpl(repository, registryTask, List.of("competency"), false);
    }

    @Test
    void certificateTaskNotStartedWhenFlagOff() {
        update(null);
        verify(registryTask, never()).processAsync(anyString(), anyCollection());
    }

    @Test
    void certificateTaskStartedWhenFlagOn() {
        service = new PassbookServiceImpl(repository, registryTask, List.of("competency"), true);
        update(null);
        verify(registryTask).processAsync(TARGET_USER, Set.of("100"));
    }

    @Test
    void zoneLessEffectiveDateIsReadAsUtc() {
        UserPassbook saved = update("2026-11-11 10:00:00");
        assertThat(saved.getKey().getEffectiveDate()).isEqualTo(Instant.parse("2026-11-11T10:00:00Z"));
    }

    @Test
    void isoLocalEffectiveDateIsReadAsUtc() {
        UserPassbook saved = update("2026-11-11T10:00:00");
        assertThat(saved.getKey().getEffectiveDate()).isEqualTo(Instant.parse("2026-11-11T10:00:00Z"));
    }

    @Test
    void effectiveDateWithOffsetKeepsItsInstant() {
        UserPassbook saved = update("2026-11-11T04:30:00Z");
        assertThat(saved.getKey().getEffectiveDate()).isEqualTo(Instant.parse("2026-11-11T04:30:00Z"));
    }

    @Test
    void createdDateIsUtcWithMillis() {
        UserPassbook saved = update(null);
        assertThat(saved.getAcquiredDetails().get("createdDate"))
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
        assertThat(saved.getAcquiredDetails().get("createdBy")).isEqualTo(ACTING_USER);
    }

    @Test
    void createdDateEqualsRequestEffectiveDate() {
        UserPassbook saved = update("2020-05-01 10:00:00");
        assertThat(saved.getKey().getEffectiveDate()).isEqualTo(Instant.parse("2020-05-01T10:00:00Z"));
        assertThat(saved.getAcquiredDetails().get("createdDate")).isEqualTo("2020-05-01T10:00:00.000Z");
    }

    @Test
    void createdDateEqualsEffectiveDateWhenNotPassed() {
        UserPassbook saved = update(null);
        assertThat(Instant.parse(saved.getAcquiredDetails().get("createdDate")))
                .isEqualTo(saved.getKey().getEffectiveDate().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
    }

    @SuppressWarnings("unchecked")
    private UserPassbook update(String effectiveDate) {
        AcquiredDetail acquired = new AcquiredDetail("course", "5", effectiveDate, Map.of("courseId", "do_1"));
        CompetencyDetail detail = new CompetencyDetail("100", acquired, Map.of("competencyName", "X"));
        PassbookUpdateRequest request = new PassbookUpdateRequest(
                new PassbookUpdateRequest.Payload(TARGET_USER, "competency", List.of(detail)));

        service.updatePassbook(ACTING_USER, request);

        ArgumentCaptor<List<UserPassbook>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        return captor.getValue().get(0);
    }
}
