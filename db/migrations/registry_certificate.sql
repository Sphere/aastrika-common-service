-- Competency certificates created directly on the Sunbird RC registry (/v1/certificate/registry/*),
-- separate from the passbook flow's user_competency_certificate. One row per (user, competency).
-- The certificate data itself lives in the registry ("V_<entity_name>" + its search index); this row
-- tracks it. The rendered SVG is in registry_certificate_svg so status reads stay small.
-- Run manually per environment (spring.jpa.hibernate.ddl-auto is none — see TRIAGE T-002).
CREATE TABLE IF NOT EXISTS registry_certificate (
    id              uuid         PRIMARY KEY,
    root_org_id     varchar(64)  NOT NULL,
    user_id         varchar(64)  NOT NULL,
    user_name       varchar(256) NOT NULL,   -- printed on the certificate
    competency_id   varchar(64)  NOT NULL,
    competency_name varchar(256) NOT NULL,   -- printed on the certificate
    entity_name     varchar(128) NOT NULL,   -- registry schema (template) title
    registry_osid   varchar(64),             -- registry record id; null until the registry create succeeds
    issued_date     varchar(10)  NOT NULL,   -- dd-MM-yyyy (UTC) as printed; reused on retry
    status          varchar(16)  NOT NULL,
    message         varchar(512),            -- fixed "CODE: text" when FAILED
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    CONSTRAINT uq_registry_certificate_user_competency UNIQUE (user_id, competency_id),
    CONSTRAINT ck_registry_certificate_status CHECK (status IN ('PENDING', 'GENERATED', 'FAILED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_registry_certificate_osid ON registry_certificate (registry_osid);
CREATE INDEX IF NOT EXISTS idx_registry_certificate_org ON registry_certificate (root_org_id);
CREATE INDEX IF NOT EXISTS idx_registry_certificate_competency ON registry_certificate (competency_id);

-- Rendered certificate (SVG, ~650 KB with embedded images), stored once at generation and served as the
-- download without re-rendering on the registry. The PNG thumbnail is made from it on each request.
CREATE TABLE IF NOT EXISTS registry_certificate_svg (
    certificate_id  uuid         PRIMARY KEY REFERENCES registry_certificate (id) ON DELETE CASCADE,
    svg             text         NOT NULL,
    rendered_at     timestamptz  NOT NULL
);
