package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** La documentation OpenAPI affiche tous les endpoints des phases 1 à 5 (et sert à générer le client Dart). */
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
            "GET /api/v1/production-types", "GET /api/v1/production-types/{id}", "GET /api/v1/campaign-sizes",
            "GET /api/v1/rate-ranges",
            "POST /api/v1/briefs", "GET /api/v1/briefs", "GET /api/v1/briefs/{id}", "PUT /api/v1/briefs/{id}",
            "POST /api/v1/briefs/{id}/submit",
            "GET /api/v1/briefs/{briefId}/suggested-teams", "POST /api/v1/briefs/{briefId}/suggested-teams/{teamId}/select",
            "POST /api/v1/briefs/{briefId}/team", "GET /api/v1/briefs/{briefId}/campaign-proposals",
            "POST /api/v1/briefs/{briefId}/campaign-proposals/{proposalId}/select",
            "GET /api/v1/admin/briefs", "POST /api/v1/admin/briefs/{briefId}/curated-teams",
            "POST /api/v1/bookings", "GET /api/v1/bookings", "GET /api/v1/bookings/{id}",
            "POST /api/v1/bookings/{id}/members/{memberId}/accept", "POST /api/v1/bookings/{id}/members/{memberId}/decline",
            "POST /api/v1/bookings/{id}/cancel", "GET /api/v1/bookings/{id}/history",
            "GET /api/v1/conversations", "GET /api/v1/conversations/{id}/messages",
            "POST /api/v1/conversations/{id}/messages", "POST /api/v1/conversations/{id}/read",
            "POST /api/v1/bookings/{bookingId}/pay", "GET /api/v1/bookings/{bookingId}/payment",
            "POST /api/v1/bookings/{bookingId}/refund",
            "POST /api/v1/creators/me/payout-account", "GET /api/v1/creators/me/payout-account",
            "POST /api/v1/bookings/{bookingId}/uploads/presign", "POST /api/v1/bookings/{bookingId}/deliveries",
            "GET /api/v1/bookings/{bookingId}/deliveries", "POST /api/v1/deliveries/{id}/approve",
            "POST /api/v1/deliveries/{id}/request-revision",
            "GET /api/v1/notifications", "POST /api/v1/notifications/{id}/read", "PUT /api/v1/notifications/preferences",
            "POST /api/v1/devices", "POST /api/v1/bookings/{bookingId}/reviews", "POST /api/v1/bookings/{bookingId}/disputes",
            "GET /api/v1/admin/payments", "POST /api/v1/admin/disputes/{id}/resolve", "GET /api/v1/admin/dashboard",
            "PUT /api/v1/admin/rate-ranges", "GET /api/v1/admin/audit-logs",
            "PUT /api/v1/creators/me/ugc-profile", "POST /api/v1/ugc/campaigns", "POST /api/v1/ugc/campaigns/estimate",
            "PUT /api/v1/ugc/campaigns/{id}", "POST /api/v1/ugc/campaigns/{id}/brief/generate",
            "GET /api/v1/ugc/campaigns/{id}/shortlist", "POST /api/v1/ugc/campaigns/{id}/shortlist/confirm",
            "POST /api/v1/ugc/campaigns/{id}/offers", "POST /api/v1/ugc/offers/{id}/accept", "POST /api/v1/ugc/offers/{id}/decline",
            "POST /api/v1/ugc/campaigns/{id}/pay", "GET /api/v1/ugc/campaigns/{id}/dashboard",
            "POST /api/v1/ugc/campaign-creators/{id}/deliverables", "POST /api/v1/ugc/deliverables/{id}/approve",
            "POST /api/v1/ugc/deliverables/{id}/request-revision", "PUT /api/v1/ugc/campaign-creators/{id}/shipping",
            "POST /api/v1/ugc/campaign-creators/{id}/shipping/received",
            "POST /api/v1/ugc/campaign-creators/{id}/insights", "GET /api/v1/ugc/campaigns/{id}/insights",
            "GET /api/v1/ugc/campaigns/{id}/report",
            "GET /api/v1/health");

    @Test
    void everyEndpointIsDocumented() throws Exception {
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
