package org.aastrika.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aastrika.dto.request.CompetencyCertificateRequest;
import org.aastrika.dto.response.AppResponse;

/** Competency certificates created directly on the Sunbird RC registry, issued from the passbook flow. */
public interface RegistryCertificateService {

    record CertificateFile(byte[] body, String fileName) { }

    /**
     * What one certificate needs; {@code entityName} is the registry schema (template) title.
     * {@code additionalFields} (may be null) are extra template fields sent to the registry alongside the
     * standard name, courseName, competencyName and date.
     */
    record IssueRequest(String entityName, String rootOrgId, String userId, String userName,
                        String competencyId, String competencyName, Map<String, Object> additionalFields) { }

    /**
     * Creates (or returns the already generated) certificate for the user and competency; used by the
     * passbook certificate task. A failure is saved on the row (status FAILED), not thrown.
     */
    Map<String, Object> issue(IssueRequest request);

    /** Rows matching all given filters (rootOrgId, userId, competencyId), newest first. */
    AppResponse<List<Map<String, Object>>> getStatus(CompetencyCertificateRequest request);

    /** The SVG of one generated certificate by its row id; backs the downloadUrl. */
    CertificateFile downloadFile(UUID id);

    /** The PNG thumbnail of one generated certificate by its row id; backs the thumbnailUrl. */
    CertificateFile thumbnail(UUID id);
}
