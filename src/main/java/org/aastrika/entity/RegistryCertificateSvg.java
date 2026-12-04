package org.aastrika.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Maps {@code registry_certificate_svg}: the rendered certificate (SVG) of a {@link RegistryCertificate},
 * kept apart so status reads stay small. The PNG thumbnail is made from it on each request.
 * Schema: {@code db/migrations/registry_certificate.sql}.
 */
@Entity
@Table(name = "registry_certificate_svg")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RegistryCertificateSvg {

    @Id
    @Column(name = "certificate_id")
    private UUID certificateId;

    @Column(name = "svg")
    private String svg;

    @Column(name = "rendered_at")
    private Instant renderedAt;
}
