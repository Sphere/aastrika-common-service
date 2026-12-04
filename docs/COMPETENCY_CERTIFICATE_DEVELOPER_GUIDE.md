# Competency Certificate — Developer Guide

How competency certificates are generated on the Sunbird RC registry, stored, and served (status,
thumbnail, download), at code level. For the functional walkthrough and demo script, see
[`COMPETENCY_CERTIFICATE_DEMO.md`](COMPETENCY_CERTIFICATE_DEMO.md).

Use this guide when you need to change this feature, debug it, or build another certificate type the
same way.

---

## 1. Overview

```
 PATCH /user/v1/passbook
        │  passbook saved, response returned immediately
        ▼  (async, competencyCertificateExecutor)
 RegistryCompetencyCertificateTaskImpl
   user read ─► rootOrgId, learner name
   form/read ─► org enabled? allowed competencies? template (= registry schema)
   passbook  ─► all required levels (1–5) present?
        │  for each eligible competency
        ▼
 RegistryCertificateServiceImpl.issue()
   registry_certificate row (PENDING) ─► registry CREATE ─► osid saved
                                      ─► registry RENDER (SVG) ─► registry_certificate_svg
                                      ─► GENERATED  (or FAILED + reason, retried next update)

 POST /v1/certificate/competency/status          ─► rows + thumbnailUrl + downloadUrl
 GET  /v1/certificate/competency/thumbnail/{id}  ─► PNG made from the stored SVG (JSVG)
 GET  /v1/certificate/competency/download/{id}   ─► the stored SVG
```

Key design points:

- **No RC-proxy mapper.** The service calls the Sunbird RC registry directly. The registry signs the
  certificate itself (signature service) and renders it from the schema's template (certificate-api).
- **Render once, store the SVG.** Creation renders the certificate once and keeps the SVG in our
  database, so status, thumbnail and download never wait on the registry (~6 s per render).
- **Thumbnail on the fly.** The PNG preview is made from the stored SVG on each request (~40 ms) and
  cached by the browser; it is not stored.
- **One certificate per user and competency**, enforced by a unique key. Re-triggering never creates a
  second registry record.
- **No token.** The certificate schemas are `anonymous`, so the registry calls carry no
  `Authorization` header.

---

## 2. Components

| Layer | Class / file | Responsibility |
|---|---|---|
| Trigger | `service/impl/PassbookServiceImpl.updatePassbook` | After saving the passbook, starts the task when `competency-certificate.enabled` is true and `typeName` is `competency` |
| Task | `service/RegistryCompetencyCertificateTask`, `service/impl/RegistryCompetencyCertificateTaskImpl` | Async eligibility checks (user read, form/read, passbook levels), then `issue()` per competency |
| Org config | `service/CompetencyCertificateConfigProvider`, `service/impl/FormReadCertificateConfigProvider` | Reads `orgData.certificateConfig.competency` (`competencyIds`, `templateUrl`) from form/read |
| User | `client/UserProvisioningClient.readUser` | `rootOrgId`, `firstName`, `lastName` |
| Executor | `config/CompetencyCertificateAsyncConfig` | `competencyCertificateExecutor` (1–2 threads, queue 200; a full queue drops the task, retried on the next update) |
| Issue + read | `service/RegistryCertificateService`, `service/impl/RegistryCertificateServiceImpl` | `issue()`, `getStatus()`, `downloadFile()`, `thumbnail()` |
| Registry HTTP | `client/RegistryCertificateClient` | `create(entityName, fields)` → osid; `download(entityName, osid, accept)` → rendered bytes |
| Thumbnail | `util/SvgThumbnailRenderer` | SVG → PNG with JSVG; data-only image loading; `text-anchor` fix |
| API | `controller/CertificateController` | `/competency/status`, `/competency/thumbnail/{id}`, `/competency/download/{id}` |
| Entities | `entity/RegistryCertificate`, `entity/RegistryCertificateSvg` + repositories | Our two tables |
| DTO | `dto/request/CompetencyCertificateRequest` | Status filters |
| Schema | `db/migrations/registry_certificate.sql` | Creates both tables |

---

## 3. Configuration

| Property | Env var | Default | Purpose |
|---|---|---|---|
| `competency-certificate.enabled` | `COMPETENCY_CERTIFICATE_ENABLED` | code default `false` | Master switch for the passbook trigger. Keep `false` unless the environment is ready |
| `competency-certificate.required-levels` | — | `1,2,3,4,5` | Passbook `contextid` values a competency needs |
| `competency-certificate.worker.*` | — | 1 / 2 / 200 | Executor core size / max size / queue capacity |
| `registry.url` | `REGISTRY_URL` | `http://localhost:6083` | Sunbird RC registry base URL |
| `registry.certificate.template-key` | `REGISTRY_CERT_TEMPLATE_KEY` | `html` | Key in the schema's `certificateTemplates` map (see §6.3). Not the output format |
| `registry-certificate.public-base-url` | `REGISTRY_CERT_PUBLIC_BASE_URL` | `http://localhost:7011` | Base of `thumbnailUrl` / `downloadUrl`; on stage/prod, the gateway URL that reaches this service |
| `registry-certificate.thumbnail-width` | `REGISTRY_CERT_THUMBNAIL_WIDTH` | `400` | PNG thumbnail width in px |
| `form.read-url` | `FORM_READ_URL` | portal staging | Org certificate config |
| `learn-service.url` + `learn-service.user.read-path` | `LEARN_SERVICE_URL` | — | User read |

Dependency: `com.github.weisj:jsvg:1.6.1` (`pom.xml`) for the thumbnail. Pure Java, no transitive
dependencies, MIT.

---

## 4. Data model

### 4.1 Our tables (PostgreSQL, `db/migrations/registry_certificate.sql`)

**`registry_certificate`** — one row per (user, competency); everything needed for tracking.

| Column | Notes |
|---|---|
| `id` uuid PK | Used in `thumbnailUrl` / `downloadUrl` |
| `root_org_id`, `user_id`, `competency_id` | Status filters. `UNIQUE (user_id, competency_id)` |
| `user_name`, `competency_name` | As printed on the certificate |
| `entity_name` | Registry schema (template) title used to create it; fixed for the life of the certificate |
| `registry_osid` | Registry record id; null until the registry create succeeds. Unique |
| `issued_date` | `dd-MM-yyyy` (UTC) as printed; set once, reused on retry |
| `status` | `PENDING` → `GENERATED` or `FAILED` |
| `message` | `CODE: text` when `FAILED` (fixed text only, safe to return — SECURITY.md 2.6) |
| `created_at`, `updated_at` | |

**`registry_certificate_svg`** — the rendered certificate, kept apart so status reads stay small.

| Column | Notes |
|---|---|
| `certificate_id` uuid PK, FK → `registry_certificate.id` `ON DELETE CASCADE` | |
| `svg` text | The `<svg>…</svg>` from the registry render (~650 KB, mostly embedded base64 images) |
| `rendered_at` | |

### 4.2 Registry side (where the registry keeps things)

| What | Where |
|---|---|
| Certificate record | Registry DB table `"V_<EntityName>"` (e.g. `"V_Cmptncy_test"`), one column per field, plus `osid`, `_osSignedData`, `osOwner`, `osCreatedAt`, … Table and columns are created on first insert |
| Search copy | Elasticsearch index for the schema (`POST /api/v1/<Entity>/search`) |
| Schema (incl. `certificateTemplates`) | Registry DB table `"V_Schema"`, column `schema` (JSON); loaded into memory/Redis when published |
| Template file | AWS S3 bucket `sunbirdcert`, key `Issuer/<issuer osid>/schema/documents/<uuid>-<name>.html` — referenced as `minio://…` (§6.3) |
| Rendered certificate | Not stored by the registry; rendered on every request |

---

## 5. Generation flow (passbook trigger)

### 5.1 Eligibility — `RegistryCompetencyCertificateTaskImpl.process`

1. **User read** → `rootOrgId` (missing → skip, WARN) and learner name (`firstName lastName`).
2. **Form/read** for `rootOrgId` → `orgData.certificateConfig.competency`:
   - section or `competencyIds` missing → org not set up → stop (DEBUG);
   - `competencyIds: []` → all competencies allowed; otherwise intersect with the payload's ids;
   - `templateUrl` blank → stop (WARN). Its value is the **registry schema title**.
3. **Passbook** (`user_passbook_v2`, single partition, only the candidates) → set of `contextid` per
   competency, and `additionalParams.competencyName`.
4. For each competency holding **all** required levels → `issue(IssueRequest(entityName, rootOrgId,
   userId, userName, competencyId, competencyName or id, null))`. Each competency is isolated: one
   failure does not stop the others.

Only the competencies in the update's payload are evaluated. The task never throws to the caller.

### 5.2 `issue()` — idempotent create — `RegistryCertificateServiceImpl.issue`

```
find row by (user_id, competency_id)
  GENERATED            → return it (no registry call)
  none                 → insert PENDING row (unique key; a concurrent insert returns the winner's row)
  registry_osid null   → registry CREATE → save osid immediately
                         (so a later render failure never causes a second registry record)
  registry RENDER (SVG) → save registry_certificate_svg
  → GENERATED, message null
on any step failure    → FAILED + "CODE: text"; next call retries only the missing step
```

Failure codes stored in `message`:

| Code | Meaning |
|---|---|
| `REGISTRY_REJECTED` | Registry create returned 4xx/5xx (unknown or draft schema, validation error, signature service down) |
| `REGISTRY_UNAVAILABLE` | Registry not reachable (I/O, timeout) |
| `REGISTRY_ERROR` | Other client error on create |
| `REGISTRY_NO_OSID` | Create answered without `result.<entity>.osid` |
| `RENDER_FAILED` | Render returned 4xx/5xx (e.g. missing `_osSignedData`, certificate-api down → 400) |
| `RENDER_UNAVAILABLE` | Render not reachable |
| `RENDER_EMPTY` | Render returned no `<svg>` |

Fields sent to the registry (`createOnRegistry`): `IssueRequest.additionalFields` (if any), then always
`name`, `courseName`, `competencyName` (both = competency name, because schemas use one or the other)
and `date`. The registry accepts undeclared fields (§6.3), and each schema's credential template picks
the ones it uses.

**Adding a field to the certificate:** add it to the template (and its credential template) in
rc-setup, then put the value into `additionalFields` where the task builds the `IssueRequest`
(`RegistryCompetencyCertificateTaskImpl`), from a real source such as the passbook row, the user read or
the org config. The passbook task passes `null` today. A standard field with the same name overrides
an additional one.

Timing: create ~1 s + render ~5–7 s, in the background.

---

## 6. Registry calls in detail

Both calls are in `client/RegistryCertificateClient`. It has its own `RestTemplate` (connect 10 s,
read 30 s) because a render is slow. Nothing is logged there: the payload carries the learner's name.

### 6.1 Create

```bash
curl -s -X POST "$REGISTRY_URL/api/v1/Cmptncy_test" \
  -H 'Content-Type: application/json' \
  -d '{"name":"Test Learner","courseName":"Test Competency","competencyName":"Test Competency","date":"04-12-2026"}'
```

Response (HTTP 200) — the service reads only `result.<entity>.osid`:

```json
{ "id": "sunbird-rc.registry.create", "responseCode": "OK",
  "params": { "status": "SUCCESSFUL", "errmsg": "" },
  "result": { "Cmptncy_test": { "osid": "1-40612ee1-8a1a-48d3-9c67-e92ba8a7658d" } } }
```

Inside the registry (`RegistryEntityController.postEntity`):

1. `authorizeManageEntity` — schema roles contain `anonymous` → no token needed.
2. JSON-schema validation (everit, draft-07).
3. Signing (`RegistryServiceImpl.generateCredentials`): `{data, credentialTemplate}` → signature service
   (`sign_url`) → W3C Verifiable Credential with `RsaSignature2018` proof → stored as `_osSignedData`.
4. Audit fields (`osOwner`, `osCreatedAt`, …), insert into `"V_<Entity>"`, index in Elasticsearch.
5. Return the generated `osid`.

### 6.2 Render (used once, at creation)

```bash
curl -s "$REGISTRY_URL/api/v1/Cmptncy_test/<osid>" \
  -H 'Accept: image/svg+xml' \
  -H 'template-key: html'
```

Response (HTTP 200, ~650 KB): the filled template as-is — `<head></head><body …><svg …>…</svg></body>`.
The service keeps only `<svg…>…</svg>` (`render()`).

Inside the registry (`RegistryEntityController.getEntityType` → `CertificateServiceImpl.getCertificate`):

1. Read the record and parse `_osSignedData` (no signed data → 400).
2. Template URL: `certificateTemplates[template-key]` → `minio://<key>` → pre-signed S3 URL (2 h).
3. `POST pdf_url` (certificate-api `/api/v1/certificate`) with `{templateUrl, certificate (signed VC),
   entityId, entityName}` and the same `Accept`.
4. certificate-api builds the QR code from the signed credential, fetches the template, fills it with
   Handlebars (`credentialSubject.*` + QR image) and returns it. For `application/pdf` it prints it in
   headless Chrome (fixed A4 portrait — landscape templates are cut off; not used).

### 6.3 Headers and template lookup

- **`Accept`** chooses the **output format** (`image/svg+xml`, `text/html`, `application/pdf`).
- **`template-key`** chooses **which template**: a key in the schema's
  `_osConfig.certificateTemplates` map. rc-setup always saves templates under the key `html`
  (`rc-core-ui/rc-setup/src/app/issure/preview-html/preview-html.component.ts:573`):

  ```json
  "_osConfig": { "roles": ["anonymous"],
                 "certificateTemplates": { "html": "minio://Issuer/<issuer>/schema/documents/<uuid>-cmptncy_test.html" } }
  ```

- **`minio://` is only a prefix.** The registry's file storage uses the MinIO Java client (an S3 client)
  pointed at AWS S3 (`filestorage_connection_url`, bucket `sunbirdcert`).
- Without `template-key` the registry falls back to a default template URL that does not exist → render
  fails.

---

## 7. Read APIs

### 7.1 Status — `POST /v1/certificate/competency/status`

```json
{ "request": { "filters": { "rootOrgId": "", "userId": "<USER_ID>", "competencyId": "" } } }
```

All non-blank filters are applied together (query-by-example); at least one is required (400
otherwise). Newest first. Each item:

```json
{ "id": "a6a9768b-…", "rootOrgId": "…", "userId": "…", "competencyId": "104",
  "competencyName": "Fifth Competency", "entityName": "Comp_two", "registryOsid": "1-…",
  "issuedDate": "02-12-2026", "status": "GENERATED", "isCertificateGenerated": true, "message": null,
  "thumbnailUrl": "<public-base-url>/v1/certificate/competency/thumbnail/a6a9768b-…",
  "downloadUrl":  "<public-base-url>/v1/certificate/competency/download/a6a9768b-…",
  "createdAt": "…", "updatedAt": "…" }
```

`thumbnailUrl` / `downloadUrl` are null unless `GENERATED`. The page shows one card per generated
certificate and the learner picks which one to download.

### 7.2 Thumbnail — `GET /v1/certificate/competency/thumbnail/{id}`

Returns `image/png` (400 px ≈ 26 KB), `Cache-Control: private, max-age=86400`. 404 if the id is unknown
or not generated; 502 if the PNG cannot be made.

`SvgThumbnailRenderer.toPng`:

1. `liftTextAnchor` — JSVG 1.6 ignores `text-anchor` on `<tspan>`, which is how rc-setup templates centre
   text; the anchor is copied onto the parent `<text>` (only in the copy being rendered).
2. JSVG loads the SVG with a **data-only `ResourceLoader`**: embedded `data:` images load; any `http:`
   / `file:` reference is refused, so rendering never makes a network or file request.
3. Draw scaled to the configured width on a white background (antialiasing, bicubic), encode PNG.

Timing: ~40 ms warm; ~0.5 s for the first one after a restart (JIT warm-up). Fonts not installed on the
server (templates use `Roboto`) fall back to system fonts — fine at thumbnail size.

### 7.3 Download — `GET /v1/certificate/competency/download/{id}`

Returns the stored SVG: `image/svg+xml`, `Content-Disposition: attachment;
filename="certificate-<competencyId>.svg"`. If the stored SVG row is missing it is re-rendered from the
registry and stored again.

Download and thumbnail return the file itself, not the `AppResponse` envelope — a documented
exception in `CLAUDE.md`.

---

## 8. Registry schema requirements

A template (schema) works with this flow when:

| Requirement | Why | If not |
|---|---|---|
| Status `PUBLISHED` in rc-setup | Only published schemas are loaded; usable immediately, no registry restart | Create fails → `REGISTRY_REJECTED` |
| `_osConfig.roles` contains `anonymous` | No token is sent | 401/403 → `REGISTRY_REJECTED` |
| `certificateTemplates` has the key from `registry.certificate.template-key` (`html`) | Render looks it up | `RENDER_FAILED` |
| Its credential template / HTML use `name`, `date` and `courseName` or `competencyName` | Those are the fields sent | The field prints blank (create still succeeds) |
| Its title equals the org's form/read `templateUrl` (case-sensitive) | It is the registry entity name | `REGISTRY_REJECTED` |

The registry environment must have the **signature service** and **certificate-api** reachable from
the registry pod (`sign_url`, `pdf_url` in `registry-env`).

Known template issue: the rc-setup credential template hard-codes `issuanceDate` (2021) and a sample
`issuer`; fix in rc-setup before production use.

---

## 9. Local development

Tunnels (the registry and Cassandra are not exposed publicly):

```bash
ssh -N -L 6083:localhost:6083 -i <key> ubuntu@<vm>     # registry
ssh -N -L 9042:localhost:9042 -i <key> ubuntu@<vm>     # Cassandra (YCQL)
```

App environment: `COMPETENCY_CERTIFICATE_ENABLED=true`, `DATABASE_URL` for your Postgres, optionally
`RATING_AGGREGATION_ENABLED=false` (no Kafka). Run `db/migrations/registry_certificate.sql` once.

Gotchas:

- **Registry `/health` shows signature and certificate-api DOWN** on stage even though they work: only
  `sign_url`/`pdf_url` are set in `registry-env`, not the health-check URLs. Trust a real create/render.
- **Cassandra "No node was available"** locally: the cluster has three YCQL nodes; only the tunnelled one
  is reachable, so a brief drop of its connection leaves the driver with no node. Retry. Not an issue
  in-cluster.
- Driver `ChannelPool` warnings about `10.0.x.x` peers are expected through the tunnel.

---

## 10. Verifying a certificate end to end

```bash
# 1. trigger (learner has levels 1–4 already)
curl -s -X PATCH localhost:7011/user/v1/passbook -H 'Content-Type: application/json' \
  -H 'x-authenticated-userid: <ACTING_USER>' \
  -d '{"request":{"userId":"<USER>","typeName":"competency","competencyDetails":[{"competencyId":"<C>",
       "additionalParams":{"competencyName":"<NAME>"},"acquiredDetails":{"acquiredChannel":"course",
       "competencyLevelId":"5"}}]}}'

# 2. our record
psql … -c "SELECT competency_id, entity_name, registry_osid, status, message FROM registry_certificate WHERE user_id='<USER>'"

# 3. registry record (signed)
curl -s localhost:6083/api/v1/<ENTITY>/<OSID> -H 'Accept: application/json'   # expect _osSignedData

# 4. APIs
curl -s -X POST localhost:7011/v1/certificate/competency/status -H 'Content-Type: application/json' \
  -d '{"request":{"filters":{"userId":"<USER>"}}}'
# open thumbnailUrl; curl -OJ downloadUrl
```

Registry DB checks (registry's own database, `connectionInfo_uri` in `registry-env`):

```sql
SELECT "osid", "name", "courseName", "date", length("_osSignedData") FROM "V_<ENTITY>" WHERE "osid" = '<OSID>';
SELECT "name", "status", "schema" FROM "V_Schema";
```

Unit tests: `PassbookServiceImplTest` (trigger on/off), `CertificateControllerTest` (controller
wiring).

---

## 11. Building another certificate type the same way

1. **Template**: create and publish the schema in rc-setup (anonymous role, `html` template entry, the
   fields you will send). Note its title.
2. **Config**: decide where the template title comes from (org form/read like competency, or a
   property).
3. **Table**: copy `registry_certificate` / `registry_certificate_svg` with the business key of the new
   type (e.g. `(user_id, program_id)`) as the unique constraint. Keep `registry_osid`, `entity_name`,
   `issued_date`, `status`, `message`.
4. **Issue**: reuse `RegistryCertificateClient` as-is. Copy the `issue()` pattern: find by business key →
   return if `GENERATED` → insert `PENDING` (unique key) → create (save osid first) → render once → store
   SVG → `GENERATED` / `FAILED` with a fixed code.
5. **Trigger**: an `@Async` task on its own executor (no `CallerRunsPolicy`), started after the business
   event is persisted, never throwing to the caller; eligibility checks inside the task.
6. **Read APIs**: status by filters returning `thumbnailUrl`/`downloadUrl`; thumbnail via
   `SvgThumbnailRenderer` (reuse); download serving the stored SVG. Add the file endpoints to the
   envelope exceptions in `CLAUDE.md`.
7. **Config / migration / docs**: new properties with env overrides, a manual `db/migrations/*.sql`
   (`ddl-auto` stays `none`), and a demo guide for the functional view.

---

## 12. Known limitations

- **PDF** is not offered: the certificate-api prints a fixed A4 portrait page, which cuts landscape
  templates. Needs a certificate-api change.
- **Storage**: ~650 KB SVG per certificate (embedded images in the template).
- **Unauthenticated file URLs**: thumbnail/download are reachable by anyone who has the URL (random
  UUID), behind the gateway — the same model as the mapper's S3 links.
- **Orphan registry records**: if the registry create succeeds but saving our row fails, the registry
  keeps a record we do not reference. Harmless (anonymous, never shown); the next update creates another.
- **Passbook update is the only trigger**: a full executor queue drops the task with a WARN, and the next
  passbook update for that competency retries it. Learners who completed all levels before go-live get a
  certificate only on their next passbook update. A future backfill batch can call `issue()` directly.
- **Thumbnail fidelity** depends on JSVG's SVG support; the download (SVG) is always exact.
- **Container fonts**: the image needs a TrueType font (e.g. `fonts-dejavu-core`) for thumbnail text.

---

## 13. Deployment checklist

- [ ] Run `db/migrations/registry_certificate.sql` (and `user_competency_certificate_drop.sql` if the old
      table exists).
- [ ] Set `REGISTRY_URL`, `REGISTRY_CERT_PUBLIC_BASE_URL` (gateway URL), `COMPETENCY_CERTIFICATE_ENABLED`.
- [ ] Registry: signature service and certificate-api reachable (`sign_url`, `pdf_url`); schemas published
      and anonymous.
- [ ] Org form/read: `certificateConfig.competency.competencyIds` and `templateUrl` (= schema title).
- [ ] Gateway: route `/v1/certificate/competency/*`.
- [ ] Image: `fonts-dejavu-core` installed.
- [ ] Frontend: uses `/competency/status`, `thumbnailUrl`, `downloadUrl`.

---

## 14. References

| Topic | Location |
|---|---|
| Registry create / render endpoints | `sunbird-rc-core` `RegistryEntityController.java` (`postEntity` ~228, `getEntityType` ~426, `getTemplateUrlFromRequest` ~459) |
| Signing on create | `sunbird-rc-core` `RegistryServiceImpl.generateCredentials` (~247) |
| Render via certificate-api | `sunbird-rc-core` `CertificateServiceImpl.getCertificate`; `services/certificate-api/src/routes/certificate_controller.js` |
| Template storage (S3 via MinIO client) | `sunbird-rc-core` `FileStorageService.java` (`getSignedUrl`, 2 h) |
| Registry table layout | `sunbird-rc-core` `sink/jdbc/JdbcGraph.java` (`V_<label>`, columns added on demand) |
| Template key `html` | `rc-core-ui/rc-setup/src/app/issure/preview-html/preview-html.component.ts:573` |
| Registry repo / branch | `Sphere/sunbird-rc-core` @ `0.0.13.1-work` |
| Functional guide | `docs/COMPETENCY_CERTIFICATE_DEMO.md` |
