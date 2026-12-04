package org.aastrika.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * Creates and renders certificates directly on the Sunbird RC registry (no RC-proxy mapper).
 * Create: {@code POST {registry}/api/v1/{entityName}} returns {@code result.{entityName}.osid}; the
 * registry signs the credential itself. Download: {@code GET {registry}/api/v1/{entityName}/{osid}}
 * with {@code Accept} and {@code template-key}; the registry renders it on the fly through the
 * certificate-api. The certificate schemas are anonymous, so no token is sent.
 *
 * <p>Failures propagate as {@code RestClientException}. Nothing is logged here: the payload carries
 * the learner's name (SECURITY.md 2.5).
 */
@Component
public class RegistryCertificateClient {

    private final RestTemplate restTemplate;
    private final String registryUrl;
    private final String templateKey;

    public RegistryCertificateClient(
            @Value("${registry.url:http://localhost:6083}") String registryUrl,
            @Value("${registry.certificate.template-key:html}") String templateKey) {
        // Own RestTemplate: a render takes ~5-7 s on stage (headless-browser render), so it gets its
        // own read timeout instead of sharing the content one.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.restTemplate = new RestTemplate(factory);
        this.registryUrl = registryUrl;
        this.templateKey = templateKey;
    }

    /** @return the new certificate's osid, or null if the registry answered without one */
    @SuppressWarnings("unchecked")
    public String create(String entityName, Map<String, Object> fields) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> response = restTemplate.exchange(
                registryUrl + "/api/v1/{entity}", HttpMethod.POST,
                new HttpEntity<>(fields, headers), Map.class, entityName).getBody();
        if (response != null && response.get("result") instanceof Map<?, ?> result
                && result.get(entityName) instanceof Map<?, ?> created
                && created.get("osid") instanceof String osid && !osid.isBlank()) {
            return osid;
        }
        return null;
    }

    /** Renders the certificate; {@code accept} is image/svg+xml, text/html or application/pdf. */
    public byte[] download(String entityName, String osid, MediaType accept) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(accept));
        headers.set("template-key", templateKey);
        return restTemplate.exchange(registryUrl + "/api/v1/{entity}/{osid}", HttpMethod.GET,
                new HttpEntity<>(headers), byte[].class, entityName, osid).getBody();
    }
}
