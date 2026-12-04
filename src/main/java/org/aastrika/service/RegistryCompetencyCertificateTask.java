package org.aastrika.service;

import java.util.Collection;

/** Competency certificate task on the Sunbird RC registry, started after a passbook update. */
public interface RegistryCompetencyCertificateTask {

    /**
     * Fire-and-forget: for the given competencies, issues a registry certificate to the user for each one
     * that is allowed by the user's root-org config and has all required levels in the passbook.
     * Runs on its own executor and never throws to the caller.
     */
    void processAsync(String userId, Collection<String> competencyIds);
}
