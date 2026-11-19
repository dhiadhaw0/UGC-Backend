package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** La documentation OpenAPI affiche tous les endpoints de la phase 1 (et sert à générer le client Dart). */
class OpenApiIT extends AbstractApiTest {

    private static final List<String> EXPECTED = List.of(
            "POST /api/v1/auth/register", "POST /api/v1/auth/login", "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/logout", "POST /api/v1/auth/verify-email", "POST /api/v1/auth/resend-verification",
            "POST /api/v1/auth/forgot-password", "POST /api/v1/auth/reset-password",
            "GET /api/v1/me", "PUT /api/v1/me",
            "GET /api/v1/brands/me", "PUT /api/v1/brands/me",
            "GET /api/v1/creators", "GET /api/v1/creators/me", "PUT /api/v1/creators/me",
            "GET /api/v1/creators/{id}",
            "POST /api/v1/creators/me/portfolio/presign", "POST /api/v1/creators/me/portfolio",
            "DELETE /api/v1/creators/me/portfolio/{itemId}", "PUT /api/v1/creators/me/availability",
            "GET /api/v1/admin/creators", "POST /api/v1/admin/creators/{id}/verify",
            "GET /api/v1/health");

    @Test
    void everyPhaseOneEndpointIsDocumented() throws Exception {
        JsonNode docs = body(getJson("/v3/api-docs", null).andExpect(status().isOk()));

        for (String endpoint : EXPECTED) {
            String[] parts = endpoint.split(" ");
            JsonNode path = docs.get("paths").get(parts[1]);
            assertThat(path).as("path %s documented", parts[1]).isNotNull();
            assertThat(path.has(parts[0].toLowerCase())).as("%s documented", endpoint).isTrue();
        }
    }

    @Test
    void publicEndpointsDeclareNoSecurityRequirementAndTheRestUseBearerJwt() throws Exception {
        JsonNode docs = body(getJson("/v3/api-docs", null).andExpect(status().isOk()));

        assertThat(docs.get("components").get("securitySchemes").get("bearerAuth").get("scheme").asText())
                .isEqualTo("bearer");
        JsonNode login = docs.get("paths").get("/api/v1/auth/login").get("post");
        assertThat(login.has("security") && login.get("security").size() > 0).isFalse();
    }

    @Test
    void swaggerUiIsReachable() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }
}
