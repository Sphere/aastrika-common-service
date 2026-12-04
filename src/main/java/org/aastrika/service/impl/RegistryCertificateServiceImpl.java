package org.aastrika.service.impl;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aastrika.client.RegistryCertificateClient;
import org.aastrika.dto.request.CompetencyCertificateRequest;
import org.aastrika.dto.response.AppResponse;
import org.aastrika.entity.RegistryCertificate;
import org.aastrika.entity.RegistryCertificateSvg;
import org.aastrika.exception.ApiException;
import org.aastrika.repository.RegistryCertificateRepository;
import org.aastrika.repository.RegistryCertificateSvgRepository;
import org.aastrika.service.RegistryCertificateService;
import org.aastrika.util.SvgThumbnailRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import lombok.extern.slf4j.Slf4j;

/**
 * Creates competency certificates directly on the Sunbird RC registry, renders the SVG once and stores
 * it, and serves status / thumbnail (PNG, made from the stored SVG on each request) / download (SVG)
 * from our tables. Independent of the passbook flow.
 *
 * <p>Create: registry create (osid saved straight away) → render SVG → store → GENERATED. A failure is
 * saved as FAILED with a fixed reason; calling create again retries only the missing step, so a registry
 * record is never created twice for the same user and competency. No user data is logged (SECURITY.md 2.5);
 * stored and returned messages never carry raw exception text (SECURITY.md 2.6).
 */
@Service
@Slf4j
public class RegistryCertificateServiceImpl implements RegistryCertificateService {

    private static final String API_ID = "api.registry.certificate";
    private static final MediaType SVG = MediaType.valueOf("image/svg+xml");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "updatedAt");

    private final RegistryCertificateClient client;
    private final RegistryCertificateRepository certificateRepository;
    private final RegistryCertificateSvgRepository svgRepository;
    private final SvgThumbnailRenderer thumbnailRenderer;
    private final String publicBaseUrl;

    public RegistryCertificateServiceImpl(RegistryCertificateClient client,
            RegistryCertificateRepository certificateRepository,
            RegistryCertificateSvgRepository svgRepository,
            SvgThumbnailRenderer thumbnailRenderer,
            @Value("${registry-certificate.public-base-url:http://localhost:7011}") String publicBaseUrl) {
        this.client = client;
        this.certificateRepository = certificateRepository;
        this.svgRepository = svgRepository;
        this.thumbnailRenderer = thumbnailRenderer;
        this.publicBaseUrl = publicBaseUrl;
    }

    @Override
    public Map<String, Object> issue(IssueRequest in) {
        String userId = in.userId().trim();
        String competencyId = in.competencyId().trim();
        RegistryCertificate row = certificateRepository.findByUserIdAndCompetencyId(userId, competencyId)
                .orElse(null);
        if (row != null && RegistryCertificate.GENERATED.equals(row.getStatus())) {
            return toItem(row);   // already issued
        }
        if (row == null) {
            try {
                row = certificateRepository.saveAndFlush(newRow(in));
            } catch (DataIntegrityViolationException e) {
                // A concurrent create for the same user and competency won; return its row.
                return toItem(certificateRepository.findByUserIdAndCompetencyId(userId, competencyId).orElseThrow());
            }
        }
        try {
            if (row.getRegistryOsid() == null) {
                row.setRegistryOsid(createOnRegistry(row, in.additionalFields()));
                row.setUpdatedAt(Instant.now());
                row = certificateRepository.save(row);   // keep the osid even if rendering fails
            }
            svgRepository.save(new RegistryCertificateSvg(row.getId(), render(row), Instant.now()));
            row.setStatus(RegistryCertificate.GENERATED);
            row.setMessage(null);
        } catch (GenerationFailure f) {
            row.setStatus(RegistryCertificate.FAILED);
            row.setMessage(f.getMessage());
            log.error("Registry certificate generation failed for competency {}: {}",
                    row.getCompetencyId(), f.getMessage());
        }
        row.setUpdatedAt(Instant.now());
        return toItem(certificateRepository.save(row));
    }

    @Override
    public AppResponse<List<Map<String, Object>>> getStatus(CompetencyCertificateRequest request) {
        return AppResponse.success(API_ID, find(request).stream().map(this::toItem).toList(), HttpStatus.OK);
    }

    @Override
    public CertificateFile downloadFile(UUID id) {
        RegistryCertificate row = generatedRow(id);
        return new CertificateFile(storedFile(row).getSvg().getBytes(StandardCharsets.UTF_8),
                "certificate-" + row.getCompetencyId() + ".svg");
    }

    @Override
    public CertificateFile thumbnail(UUID id) {
        RegistryCertificate row = generatedRow(id);
        String svg = storedFile(row).getSvg();
        try {
            // Made on each request (~40 ms warm); the browser caches it (Cache-Control on the endpoint).
            return new CertificateFile(thumbnailRenderer.toPng(svg), "certificate-" + row.getCompetencyId() + ".png");
        } catch (RuntimeException e) {
            log.warn("Registry certificate thumbnail could not be made: {}", e.getMessage());
            throw new ApiException(API_ID, HttpStatus.BAD_GATEWAY, "Thumbnail could not be made");
        }
    }

    private RegistryCertificate generatedRow(UUID id) {
        return certificateRepository.findById(id)
                .filter(r -> RegistryCertificate.GENERATED.equals(r.getStatus()))
                .orElseThrow(() -> new ApiException(API_ID, HttpStatus.NOT_FOUND, "Certificate not found"));
    }

    /** Stored SVG; re-rendered and stored again if its row is missing (e.g. deleted by hand). */
    private RegistryCertificateSvg storedFile(RegistryCertificate row) {
        return svgRepository.findById(row.getId()).orElseGet(() -> {
            String svg;
            try {
                svg = render(row);
            } catch (GenerationFailure f) {
                throw new ApiException(API_ID, HttpStatus.BAD_GATEWAY, f.getMessage());
            }
            return svgRepository.save(new RegistryCertificateSvg(row.getId(), svg, Instant.now()));
        });
    }

    private String createOnRegistry(RegistryCertificate row, Map<String, Object> additionalFields) {
        // name / date / competency as both courseName and competencyName: each schema's credential
        // template picks its own field, and the registry accepts undeclared ones.
        Map<String, Object> fields = new LinkedHashMap<>();
        if (additionalFields != null) {
            fields.putAll(additionalFields);
        }
        fields.put("name", row.getUserName());
        fields.put("courseName", row.getCompetencyName());
        fields.put("competencyName", row.getCompetencyName());
        fields.put("date", row.getIssuedDate());
        String osid;
        try {
            osid = client.create(row.getEntityName(), fields);
        } catch (HttpStatusCodeException e) {
            throw new GenerationFailure("REGISTRY_REJECTED", "registry returned " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new GenerationFailure("REGISTRY_UNAVAILABLE", "registry not reachable");
        } catch (RestClientException e) {
            throw new GenerationFailure("REGISTRY_ERROR", "registry call failed");
        }
        if (osid == null) {
            throw new GenerationFailure("REGISTRY_NO_OSID", "registry returned no certificate id");
        }
        return osid;
    }

    private String render(RegistryCertificate row) {
        byte[] body;
        try {
            body = client.download(row.getEntityName(), row.getRegistryOsid(), SVG);
        } catch (HttpStatusCodeException e) {
            throw new GenerationFailure("RENDER_FAILED", "registry render returned " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new GenerationFailure("RENDER_UNAVAILABLE", "registry render not reachable");
        }
        String s = body == null ? "" : new String(body, StandardCharsets.UTF_8);
        // The registry wraps the SVG in <head></head><body>…</body>; keep only <svg…>…</svg>.
        int start = s.indexOf("<svg");
        int end = s.lastIndexOf("</svg>");
        if (start < 0 || end < start) {
            throw new GenerationFailure("RENDER_EMPTY", "registry render returned no SVG");
        }
        return s.substring(start, end + "</svg>".length());
    }

    private List<RegistryCertificate> find(CompetencyCertificateRequest request) {
        CompetencyCertificateRequest.Filters filters = request.getRequest().getFilters();
        RegistryCertificate probe = new RegistryCertificate();
        if (filters != null) {
            probe.setRootOrgId(blankToNull(filters.getRootOrgId()));
            probe.setUserId(blankToNull(filters.getUserId()));
            probe.setCompetencyId(blankToNull(filters.getCompetencyId()));
        }
        if (probe.getRootOrgId() == null && probe.getUserId() == null && probe.getCompetencyId() == null) {
            throw new ApiException(API_ID, HttpStatus.BAD_REQUEST,
                    "At least one of filters.rootOrgId, filters.userId, filters.competencyId is required");
        }
        return certificateRepository.findAll(Example.of(probe), NEWEST_FIRST);   // null fields are ignored
    }

    private Map<String, Object> toItem(RegistryCertificate row) {
        boolean generated = RegistryCertificate.GENERATED.equals(row.getStatus());
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", row.getId());
        item.put("rootOrgId", row.getRootOrgId());
        item.put("userId", row.getUserId());
        item.put("competencyId", row.getCompetencyId());
        item.put("competencyName", row.getCompetencyName());
        item.put("entityName", row.getEntityName());
        item.put("registryOsid", row.getRegistryOsid());
        item.put("issuedDate", row.getIssuedDate());
        item.put("status", row.getStatus());
        item.put("isCertificateGenerated", generated);
        item.put("message", row.getMessage());
        String base = publicBaseUrl + "/v1/certificate/competency/";
        item.put("thumbnailUrl", generated ? base + "thumbnail/" + row.getId() : null);
        item.put("downloadUrl", generated ? base + "download/" + row.getId() : null);
        item.put("createdAt", row.getCreatedAt());
        item.put("updatedAt", row.getUpdatedAt());
        return item;
    }

    private static RegistryCertificate newRow(IssueRequest in) {
        Instant now = Instant.now();
        RegistryCertificate row = new RegistryCertificate();
        row.setId(UUID.randomUUID());
        row.setRootOrgId(trimToEmpty(in.rootOrgId()));
        row.setUserId(trimToEmpty(in.userId()));
        row.setUserName(trimToEmpty(in.userName()));
        row.setCompetencyId(trimToEmpty(in.competencyId()));
        row.setCompetencyName(trimToEmpty(in.competencyName()));
        row.setEntityName(trimToEmpty(in.entityName()));
        row.setIssuedDate(LocalDate.now(ZoneOffset.UTC).format(DATE_FORMAT));
        row.setStatus(RegistryCertificate.PENDING);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        return row;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** A generation step failed; the message is the stored, caller-safe {@code CODE: text}. */
    private static final class GenerationFailure extends RuntimeException {
        GenerationFailure(String code, String text) {
            super(code + ": " + text);
        }
    }
}
