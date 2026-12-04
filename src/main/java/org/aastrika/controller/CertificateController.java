package org.aastrika.controller;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import org.aastrika.dto.request.CertificateRequest;
import org.aastrika.dto.request.CompetencyCertificateRequest;
import org.aastrika.dto.response.AppResponse;
import org.aastrika.service.CertificateService;
import org.aastrika.service.RegistryCertificateService;
import org.aastrika.service.RegistryCertificateService.CertificateFile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Program and competency certificate status/download.
 *
 * <p>The un-prefixed {@code /status} and {@code /download} are the original program endpoints, kept
 * as aliases of {@code /program/*} because the portal already calls them. Remove them once the
 * portal has switched to {@code /program/*}.
 *
 * <p>Competency endpoints serve the certificates issued on the Sunbird RC registry after a passbook
 * update ({@code registry_certificate}). {@code GET /competency/download/{id}} (SVG) and
 * {@code GET /competency/thumbnail/{id}} (PNG) return the file itself, not the {@code AppResponse}
 * envelope (a file cannot be wrapped) — documented as an exception in CLAUDE.md.
 */
@RestController
@RequestMapping("/v1/certificate")
public class CertificateController {

    private static final MediaType SVG = MediaType.valueOf("image/svg+xml");

    private final CertificateService certificateService;
    private final RegistryCertificateService registryCertificateService;

    public CertificateController(CertificateService certificateService,
                                 RegistryCertificateService registryCertificateService) {
        this.certificateService = certificateService;
        this.registryCertificateService = registryCertificateService;
    }

    @PostMapping({"/program/status", "/status"})
    public ResponseEntity<AppResponse<Map<String, Object>>> status(
            @Valid @RequestBody CertificateRequest certificateRequest) {
        return ResponseEntity.ok(certificateService.getStatus(certificateRequest));
    }

    @PostMapping({"/program/download", "/download"})
    public ResponseEntity<AppResponse<Map<String, Object>>> download(
            @Valid @RequestBody CertificateRequest certificateRequest) {
        return ResponseEntity.ok(certificateService.download(certificateRequest));
    }

    @PostMapping("/competency/status")
    public ResponseEntity<AppResponse<List<Map<String, Object>>>> competencyStatus(
            @Valid @RequestBody CompetencyCertificateRequest request) {
        return ResponseEntity.ok(registryCertificateService.getStatus(request));
    }

    @GetMapping("/competency/download/{id}")
    public ResponseEntity<byte[]> competencyDownload(@PathVariable UUID id) {
        CertificateFile file = registryCertificateService.downloadFile(id);
        return ResponseEntity.ok()
                .contentType(SVG)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName() + "\"")
                .body(file.body());
    }

    @GetMapping("/competency/thumbnail/{id}")
    public ResponseEntity<byte[]> competencyThumbnail(@PathVariable UUID id) {
        CertificateFile file = registryCertificateService.thumbnail(id);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + file.fileName() + "\"")
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .body(file.body());
    }
}
