package org.aastrika.repository;

import java.util.Optional;
import java.util.UUID;

import org.aastrika.entity.RegistryCertificate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RegistryCertificateRepository extends JpaRepository<RegistryCertificate, UUID> {

    Optional<RegistryCertificate> findByUserIdAndCompetencyId(String userId, String competencyId);
}
