package org.aastrika.service.impl;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.aastrika.client.UserProvisioningClient;
import org.aastrika.config.CompetencyCertificateAsyncConfig;
import org.aastrika.entity.UserPassbook;
import org.aastrika.repository.UserPassbookRepository;
import org.aastrika.service.CompetencyCertificateConfigProvider;
import org.aastrika.service.CompetencyCertificateConfigProvider.CertificateConfig;
import org.aastrika.service.RegistryCertificateService;
import org.aastrika.service.RegistryCertificateService.IssueRequest;
import org.aastrika.service.RegistryCompetencyCertificateTask;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Competency certificate task on the Sunbird RC registry, started after a passbook update. A certificate
 * is issued for a competency when the user's root org has it allowed in form/read
 * {@code certificateConfig.competency} and the passbook holds all required levels; issued through
 * {@link RegistryCertificateService} into {@code registry_certificate}. Only the competencies in the
 * update's payload are evaluated. A FAILED certificate is retried on the next passbook update for that
 * competency; a GENERATED one is never issued again. No user identifiers are logged (SECURITY.md 2.5).
 */
@Service
@Slf4j
public class RegistryCompetencyCertificateTaskImpl implements RegistryCompetencyCertificateTask {

    private static final String TYPE_NAME = "competency";

    private final UserProvisioningClient userClient;
    private final CompetencyCertificateConfigProvider configProvider;
    private final UserPassbookRepository userPassbookRepository;
    private final RegistryCertificateService registryCertificateService;
    private final Set<String> requiredLevels;

    public RegistryCompetencyCertificateTaskImpl(
            UserProvisioningClient userClient,
            CompetencyCertificateConfigProvider configProvider,
            UserPassbookRepository userPassbookRepository,
            RegistryCertificateService registryCertificateService,
            @Value("${competency-certificate.required-levels:1,2,3,4,5}") Set<String> requiredLevels) {
        this.userClient = userClient;
        this.configProvider = configProvider;
        this.userPassbookRepository = userPassbookRepository;
        this.registryCertificateService = registryCertificateService;
        this.requiredLevels = requiredLevels;
    }

    @Async(CompetencyCertificateAsyncConfig.EXECUTOR)
    @Override
    public void processAsync(String userId, Collection<String> competencyIds) {
        try {
            process(userId, new HashSet<>(competencyIds));
        } catch (RuntimeException e) {
            log.error("Registry competency certificate task failed: {}", e.getMessage(), e);
        }
    }

    private void process(String userId, Set<String> candidates) {
        Map<String, Object> user = userClient.readUser(userId);
        String rootOrgId = user == null ? null : (String) user.get("rootOrgId");
        if (rootOrgId == null || rootOrgId.isBlank()) {
            log.warn("Registry competency certificate skipped: user read returned no rootOrgId");
            return;
        }

        Optional<CertificateConfig> config = configProvider.getConfig(rootOrgId);
        if (config.isEmpty()) {
            log.debug("Competency certificates not set up for org {}", rootOrgId);
            return;
        }
        // An empty competencyIds list means every competency is allowed.
        if (!config.get().competencyIds().isEmpty()) {
            candidates.retainAll(config.get().competencyIds());
        }
        if (candidates.isEmpty()) {
            return;
        }
        String entityName = config.get().templateId();
        if (entityName == null || entityName.isBlank()) {
            log.warn("Registry competency certificate skipped: no certificate template in org form config");
            return;
        }

        String userName = fullName(user);

        // Single-partition read of only the payload's competencies; group acquired levels (contextid)
        // per typeid, and keep the competency name printed on the certificate.
        Map<String, Set<String>> levelsByCompetency = new HashMap<>();
        Map<String, String> nameByCompetency = new HashMap<>();
        for (UserPassbook row : userPassbookRepository
                .findByKeyUserIdAndKeyTypeNameAndKeyTypeIdIn(userId, TYPE_NAME, candidates)) {
            String typeId = row.getKey().getTypeId();
            levelsByCompetency.computeIfAbsent(typeId, k -> new HashSet<>()).add(row.getKey().getContextId());
            String name = row.getAdditionalParams() == null ? null : row.getAdditionalParams().get("competencyName");
            if (name != null && !name.isBlank()) {
                nameByCompetency.putIfAbsent(typeId, name);
            }
        }

        for (String competencyId : candidates) {
            if (!levelsByCompetency.getOrDefault(competencyId, Set.of()).containsAll(requiredLevels)) {
                continue;   // not complete yet
            }
            try {
                // The certificate falls back to the id when the passbook has no name.
                registryCertificateService.issue(new IssueRequest(entityName, rootOrgId, userId, userName,
                        competencyId, nameByCompetency.getOrDefault(competencyId, competencyId), null));
            } catch (RuntimeException e) {
                // Isolate each competency so one failure does not stop the others.
                log.error("Registry competency certificate failed for competency {}: {}",
                        competencyId, e.getMessage());
            }
        }
    }

    private static String fullName(Map<String, Object> user) {
        String first = user.get("firstName") instanceof String s ? s : "";
        String last = user.get("lastName") instanceof String s ? s : "";
        return (first + " " + last).trim();
    }
}
