package com.yougc.common.web;

import com.yougc.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerIT extends AbstractIntegrationTest {

    @Autowired
    TestRestTemplate rest;

    @Test
    void healthIsPublicAndReportsUp() {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/health", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"").contains("yougc-backend");
    }

    @Test
    void protectedRouteWithoutTokenReturns401AsProblemJson() {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/anything-protected", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(response.getHeaders().getContentType().getCharset()).isEqualTo(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(response.getBody()).contains("\"code\":\"UNAUTHENTICATED\"").contains("\"status\":401");
    }

    @Test
    void openApiSchemaIsPublished() {
        ResponseEntity<String> response = rest.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"/api/v1/health\"").contains("YouGC API");
    }

    @Test
    void securityHeadersAreSent() {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/health", String.class);

        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeaders().getFirst("X-Frame-Options")).isEqualTo("DENY");
    }
}
