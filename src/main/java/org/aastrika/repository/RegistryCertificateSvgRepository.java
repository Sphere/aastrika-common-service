package org.aastrika.repository;

import java.util.UUID;

import org.aastrika.entity.RegistryCertificateSvg;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RegistryCertificateSvgRepository extends JpaRepository<RegistryCertificateSvg, UUID> {
}
