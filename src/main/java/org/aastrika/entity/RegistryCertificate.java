package org.aastrika.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Maps {@code registry_certificate} — one row per (user, competency) for certificates created directly
 * on the Sunbird RC registry. Schema: {@code db/migrations/registry_certificate.sql}.
 */
@Entity
@Table(name = "registry_certificate")
@Getter
@Setter
@NoArgsConstructor
public class RegistryCertificate {

    public static final String PENDING = "PENDING";
    public static final String GENERATED = "GENERATED";
    public static final String FAILED = "FAILED";

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "root_org_id")
    private String rootOrgId;

    @Column(name = "user_id")
    private String userId;

    /** Printed on the certificate. */
    @Column(name = "user_name")
    private String userName;

    @Column(name = "competency_id")
    private String competencyId;

    /** Printed on the certificate. */
    @Column(name = "competency_name")
    private String competencyName;

    /** Registry schema (template) title. */
    @Column(name = "entity_name")
    private String entityName;

    /** Registry record id; null until the registry create succeeds. */
    @Column(name = "registry_osid")
    private String registryOsid;

    /** {@code dd-MM-yyyy} (UTC) as printed; set once and reused on retry. */
    @Column(name = "issued_date")
    private String issuedDate;

    /** {@code PENDING}, {@code GENERATED} or {@code FAILED}. */
    @Column(name = "status")
    private String status;

    /** {@code CODE: text} when {@code FAILED}; fixed messages only, safe to return (SECURITY.md 2.6). */
    @Column(name = "message")
    private String message;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;
}
