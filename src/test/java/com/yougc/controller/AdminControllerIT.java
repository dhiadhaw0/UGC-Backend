package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Back-office : toutes les routes sont réservées aux administrateurs, les modifications sont auditées. */
class AdminControllerIT extends AbstractDeliveryTest {

    @Test
    void everyAdminRouteRejectsNonAdmins() throws Exception {
        Account brand = registerBrand("Nope");
        Account creator = registerCreator("Nope", "PHOTOGRAPHER");
        for (String path : List.of("/api/v1/admin/payments", "/api/v1/admin/dashboard", "/api/v1/admin/disputes", "/api/v1/admin/audit-logs")) {
            getJson(path, brand.accessToken()).andExpect(status().isForbidden());
            getJson(path, creator.accessToken()).andExpect(status().isForbidden());
            getJson(path, null).andExpect(status().isUnauthorized());
        }
        putJson("/api/v1/admin/rate-ranges", brand.accessToken(), Map.of("ranges", List.of())).andExpect(status().isForbidden());
        putJson("/api/v1/admin/settings/platform_fee_percent", creator.accessToken(), Map.of("value", "1")).andExpect(status().isForbidden());
    }

    @Test
    void paymentsListShowsEscrowBalanceAndFiltersByStatus() throws Exception {
        Scenario s = escrowedScenario();
        uploadAndSubmit(s.videographer, s.bookingId);
        approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isOk());
        Account admin = adminAccount();

        JsonNode page = body(getJson("/api/v1/admin/payments?status=PARTIALLY_RELEASED&size=100", admin.accessToken()).andExpect(status().isOk()));
        JsonNode mine = null;
        for (JsonNode p : page.get("content")) {
            if (p.get("bookingId").asText().equals(s.bookingId)) {
                mine = p;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(new BigDecimal(mine.get("amount").asText())).isEqualByComparingTo("800");
        assertThat(new BigDecimal(mine.get("escrowBalance").asText())).isEqualByComparingTo("300");
        assertThat(mine.get("status").asText()).isEqualTo("PARTIALLY_RELEASED");

        getJson("/api/v1/admin/payments?status=REFUNDED&size=100", admin.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.bookingId=='" + s.bookingId + "')]").isEmpty());
        getJson("/api/v1/admin/payments?sort=passwordHash,asc", admin.accessToken()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT")); // tri non autorisé : jamais de 500
    }

    @Test
    void dashboardAggregatesPlatformFigures() throws Exception {
        Scenario s = escrowedScenario();
        Account admin = adminAccount();
        JsonNode d = body(getJson("/api/v1/admin/dashboard", admin.accessToken()).andExpect(status().isOk()));

        assertThat(d.get("usersByType").get("BRAND").asLong()).isPositive();
        assertThat(d.get("usersByType").get("CREATOR").asLong()).isPositive();
        assertThat(d.get("bookingsByStatus").get("CONFIRMED").asLong()).isPositive();
        assertThat(d.get("paymentsByStatus").get("ESCROWED").asLong()).isPositive();
        assertThat(new BigDecimal(d.get("escrowedAmount").asText())).isGreaterThanOrEqualTo(new BigDecimal("800"));
        assertThat(d.has("platformRevenue")).isTrue();
        assertThat(d.has("openDisputes")).isTrue();
        assertThat(s.bookingId).isNotBlank();
    }

    @Test
    void rateRangesAreUpdatedAndAudited() throws Exception {
        Account admin = adminAccount();
        Map<String, Object> original = jdbc.queryForMap(
                "SELECT min_rate, max_rate FROM rate_ranges WHERE role = 'VIDEOGRAPHER' AND budget_tier = 'STANDARD'");
        try {
            checkRateRangeUpdate(admin);
        } finally { // les autres tests (catalogue) dépendent des tarifs de référence
            jdbc.update("UPDATE rate_ranges SET min_rate = ?, max_rate = ? WHERE role = 'VIDEOGRAPHER' AND budget_tier = 'STANDARD'",
                    original.get("min_rate"), original.get("max_rate"));
        }
    }

    private void checkRateRangeUpdate(Account admin) throws Exception {
        JsonNode updated = body(putJson("/api/v1/admin/rate-ranges", admin.accessToken(), Map.of("ranges", List.of(
                Map.of("role", "VIDEOGRAPHER", "budgetTier", "STANDARD", "minRate", "111.00", "maxRate", "999.00"))))
                .andExpect(status().isOk()));
        assertThat(updated).hasSize(1);
        assertThat(new BigDecimal(updated.get(0).get("minRate").asText())).isEqualByComparingTo("111");
        assertThat(jdbc.queryForObject("SELECT min_rate FROM rate_ranges WHERE role = 'VIDEOGRAPHER' AND budget_tier = 'STANDARD'",
                BigDecimal.class)).isEqualByComparingTo("111");

        JsonNode logs = body(getJson("/api/v1/admin/audit-logs?entityType=RateRange", admin.accessToken()).andExpect(status().isOk()));
        assertThat(logs.get("content").size()).isPositive();
        JsonNode last = logs.get("content").get(0);
        assertThat(last.get("action").asText()).isEqualTo("RATE_RANGE_UPDATED");
        assertThat(last.get("after").get("minRate").asText()).isEqualTo("111.00");

        putJson("/api/v1/admin/rate-ranges", admin.accessToken(), Map.of("ranges", List.of(
                Map.of("role", "VIDEOGRAPHER", "budgetTier", "STANDARD", "minRate", "900", "maxRate", "100")))).andExpect(status().isBadRequest());
        putJson("/api/v1/admin/rate-ranges", admin.accessToken(), Map.of("ranges", List.of())).andExpect(status().isBadRequest());
    }

    @Test
    void settingsAreChangedAuditedAndAppliedToNewPayments() throws Exception {
        Account admin = adminAccount();
        putJson("/api/v1/admin/settings/platform_fee_percent", admin.accessToken(), Map.of("value", "10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("10"));
        try {
            Scenario s = escrowedScenario();
            uploadAndSubmit(s.videographer, s.bookingId);
            approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isOk());
            assertThat(ledgerBalance(paymentIdOf(s.bookingId), "PLATFORM")).isEqualByComparingTo("50"); // 10 % de 500 €
            assertThat(ledgerBalance(paymentIdOf(s.bookingId), "CREATOR")).isEqualByComparingTo("450");
        } finally {
            putJson("/api/v1/admin/settings/platform_fee_percent", admin.accessToken(), Map.of("value", "15")).andExpect(status().isOk());
        }
        putJson("/api/v1/admin/settings/does_not_exist", admin.accessToken(), Map.of("value", "1")).andExpect(status().isNotFound());
        putJson("/api/v1/admin/settings/platform_fee_percent", admin.accessToken(), Map.of("value", " ")).andExpect(status().isBadRequest());
        JsonNode logs = body(getJson("/api/v1/admin/audit-logs?entityType=PlatformSetting", admin.accessToken()).andExpect(status().isOk()));
        assertThat(logs.get("content").size()).isGreaterThanOrEqualTo(2);
    }
}
