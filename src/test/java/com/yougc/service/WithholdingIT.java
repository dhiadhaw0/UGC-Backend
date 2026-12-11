package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Retenue à la source : désactivée par défaut, elle retire un pourcentage du versement au créateur, le pose sur le
 * compte TAX du grand livre (jamais en dehors de l'équilibre), et produit un certificat. Le séquestre reste équilibré.
 */
class WithholdingIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    @Autowired
    PlatformSettingsService settings;

    private void enable(String percent, String base) {
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "YouGC SARL", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "1234567/A/M/000", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "Tunis", null);
        settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, "true", null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_PERCENT, percent, null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_BASE, base, null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_ENABLED, "true", null);
    }

    @AfterEach
    void restore() {
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_ENABLED, "false", null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_PERCENT, "0", null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_BASE, "NET", null);
        settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, "false", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "", null);
    }

    private String transferAmount(UUID paymentId) {
        return stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]")))
                .map(f -> f.get("amount")).findFirst().orElseThrow();
    }

    private List<Map<String, Object>> documentsOf(UUID paymentId) {
        return jdbc.queryForList("SELECT * FROM invoices WHERE payment_id = ? ORDER BY number", paymentId);
    }

    @Test
    void nothingIsWithheldByDefault() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        EscrowService.ReleaseResult r = escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        assertThat(r.netAmount()).isEqualByComparingTo("425.00");
        assertThat(transferAmount(paymentId)).isEqualTo("42500");
        assertThat(ledgerBalance(paymentId, "TAX")).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT withholding_amount FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'",
                BigDecimal.class, paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void theWithholdingIsTakenOffTheTransferAndPostedToTheTaxAccount() throws Exception {
        enable("10", "NET");
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        EscrowService.ReleaseResult r = escrow.release(UUID.fromString(s.bookingId), s.videographerId); // 500 − 75 = 425 ; 10 % = 42.50

        assertThat(r.netAmount()).isEqualByComparingTo("382.50");
        assertThat(r.platformFee()).isEqualByComparingTo("75.00");
        assertThat(transferAmount(paymentId)).isEqualTo("38250");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("382.50");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("75");
        assertThat(ledgerBalance(paymentId, "TAX")).isEqualByComparingTo("42.50");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        Map<String, Object> split = jdbc.queryForMap("SELECT * FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'", paymentId);
        assertThat(split.get("withholding_amount")).hasToString("42.500");
        assertThat(split.get("withholding_percent")).hasToString("10.00");
    }

    @Test
    void aGrossBaseTakesThePercentageOfTheWholeShare() throws Exception {
        enable("10", "GROSS");
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        EscrowService.ReleaseResult r = escrow.release(UUID.fromString(s.bookingId), s.videographerId); // 10 % de 500 = 50

        assertThat(r.netAmount()).isEqualByComparingTo("375.00");
        assertThat(ledgerBalance(paymentId, "TAX")).isEqualByComparingTo("50");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void anExemptCreatorKeepsTheWholeNetAmountAndGetsNoCertificate() throws Exception {
        enable("10", "NET");
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        jdbc.update("UPDATE creators SET withholding_exempt = true WHERE id = ?", s.videographerId);

        EscrowService.ReleaseResult r = escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        assertThat(r.netAmount()).isEqualByComparingTo("425.00");
        assertThat(ledgerBalance(paymentId, "TAX")).isEqualByComparingTo("0");
        assertThat(documentsOf(paymentId)).noneMatch(d -> d.get("kind").equals("WITHHOLDING_CERTIFICATE"));
    }

    @Test
    void aCertificateAndAStatementCarryTheWithholding() throws Exception {
        enable("10", "NET");
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        List<Map<String, Object>> docs = documentsOf(paymentId);
        assertThat(docs).hasSize(3);
        Map<String, Object> certificate = docs.stream().filter(d -> d.get("kind").equals("WITHHOLDING_CERTIFICATE")).findFirst().orElseThrow();
        Map<String, Object> statement = docs.stream().filter(d -> d.get("kind").equals("PAYOUT_STATEMENT")).findFirst().orElseThrow();
        assertThat((String) certificate.get("number")).matches("CR-\\d{4}-\\d{6}");
        assertThat(certificate.get("withholding_amount")).hasToString("42.500");
        assertThat(certificate.get("withholding_percent")).hasToString("10.00");
        assertThat(certificate.get("net_paid")).hasToString("382.500");
        assertThat(statement.get("withholding_amount")).hasToString("42.500");
        assertThat(statement.get("net_paid")).hasToString("382.500");
        // la facture de commission, elle, n'est pas modifiée par la retenue
        Map<String, Object> invoice = docs.stream().filter(d -> d.get("kind").equals("COMMISSION_INVOICE")).findFirst().orElseThrow();
        assertThat(invoice.get("commission_ttc")).hasToString("75.000");
        // le créateur lit et télécharge son certificat
        JsonNode mine = body(getJson("/api/v1/invoices?kind=WITHHOLDING_CERTIFICATE", s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("content")).hasSize(1);
        getJson("/api/v1/invoices/" + certificate.get("id") + "/pdf", s.videographer.accessToken()).andExpect(status().isOk());
    }

    @Test
    void theEarningsShowTheWithholdingAndTheNetActuallyPaid() throws Exception {
        enable("10", "NET");
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        JsonNode view = body(getJson("/api/v1/creators/me/earnings", s.videographer.accessToken()).andExpect(status().isOk()));

        JsonNode total = view.get("totals").get(0);
        assertThat(total.get("released").decimalValue()).isEqualByComparingTo("382.50");
        assertThat(total.get("platformFees").decimalValue()).isEqualByComparingTo("75");
        assertThat(total.get("withheld").decimalValue()).isEqualByComparingTo("42.50");
        JsonNode item = view.get("items").get("content").get(0);
        assertThat(item.get("withholdingAmount").decimalValue()).isEqualByComparingTo("42.50");
        assertThat(item.get("netAmount").decimalValue()).isEqualByComparingTo("382.50");
    }

    @Test
    void theSettingsRefuseAnInconsistentConfiguration() throws Exception {
        Account admin = adminAccount();
        String put = "/api/v1/admin/settings/";
        // pas de taux → pas d'activation
        perform(MockMvcRequestBuilders.put(put + "withholding_enabled"), admin.accessToken(), Map.of("value", "true"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WITHHOLDING_NOT_CONFIGURED"));
        perform(MockMvcRequestBuilders.put(put + "withholding_percent"), admin.accessToken(), Map.of("value", "150"))
                .andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "withholding_base"), admin.accessToken(), Map.of("value", "HALF"))
                .andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "withholding_percent"), admin.accessToken(), Map.of("value", "10"))
                .andExpect(status().isOk());
        // un taux mais pas de facturation → refusé (le certificat part avec les factures)
        perform(MockMvcRequestBuilders.put(put + "withholding_enabled"), admin.accessToken(), Map.of("value", "true"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WITHHOLDING_NEEDS_INVOICING"));
        enable("10", "NET");
        // désactiver la facturation alors que la retenue est active est refusé
        perform(MockMvcRequestBuilders.put(put + "invoicing_enabled"), admin.accessToken(), Map.of("value", "false"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WITHHOLDING_NEEDS_INVOICING"));
        // ni mettre le taux à 0 sans désactiver
        perform(MockMvcRequestBuilders.put(put + "withholding_percent"), admin.accessToken(), Map.of("value", "0"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WITHHOLDING_NOT_CONFIGURED"));
    }

    @Test
    void anAdminExemptsACreatorAndOthersCannot() throws Exception {
        Scenario s = scenario();
        Account admin = adminAccount();
        String path = "/api/v1/admin/creators/" + s.videographerId + "/withholding-exemption";

        perform(MockMvcRequestBuilders.put(path), s.videographer.accessToken(), Map.of("exempt", true)).andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.put(path), admin.accessToken(), Map.of("exempt", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.withholdingExempt").value(true));

        assertThat(jdbc.queryForObject("SELECT withholding_exempt FROM creators WHERE id = ?", Boolean.class, s.videographerId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'WITHHOLDING_EXEMPTION_CHANGED' AND entity_id = ?",
                Integer.class, s.videographerId)).isEqualTo(1);
        perform(MockMvcRequestBuilders.put(path), admin.accessToken(), Map.of("exempt", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.withholdingExempt").value(false));
    }
}
