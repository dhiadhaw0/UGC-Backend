package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Factures de commission et relevés. Ils documentent une libération déjà faite : ils ne changent aucun montant,
 * ne se modifient jamais et ne bloquent jamais le séquestre.
 */
class InvoiceIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    @Autowired
    InvoiceService invoices;

    @Autowired
    PlatformSettingsService settings;

    private void configure(boolean enabled) {
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "YouGC SARL", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "1234567/A/M/000", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "Tunis", null);
        settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, Boolean.toString(enabled), null);
    }

    @AfterEach
    void restore() {
        settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, "false", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_VAT_PERCENT, "19", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "", null);
    }

    private List<Map<String, Object>> documentsOf(UUID paymentId) {
        return jdbc.queryForList("SELECT * FROM invoices WHERE payment_id = ? ORDER BY number", paymentId);
    }

    private JsonNode mine(Account who) throws Exception {
        return body(getJson("/api/v1/invoices", who.accessToken()).andExpect(status().isOk()));
    }

    @Test
    void nothingIsIssuedWhileInvoicingIsDisabled() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);

        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        assertThat(documentsOf(paymentIdOf(s.bookingId))).isEmpty();
    }

    @Test
    void aReleaseIssuesAnInvoiceForTheCommissionAndAStatementForThePayment() throws Exception {
        configure(true);
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        escrow.release(UUID.fromString(s.bookingId), s.videographerId); // 500 : commission 15 % = 75 TTC

        List<Map<String, Object>> docs = documentsOf(paymentId);
        assertThat(docs).hasSize(2);
        Map<String, Object> invoice = docs.stream().filter(d -> d.get("kind").equals("COMMISSION_INVOICE")).findFirst().orElseThrow();
        Map<String, Object> statement = docs.stream().filter(d -> d.get("kind").equals("PAYOUT_STATEMENT")).findFirst().orElseThrow();
        assertThat((String) invoice.get("number")).matches("FA-\\d{4}-\\d{6}");
        assertThat((String) statement.get("number")).matches("RV-\\d{4}-\\d{6}");
        assertThat(invoice.get("commission_ttc")).hasToString("75.000");
        assertThat(invoice.get("commission_ht")).hasToString("63.030");
        assertThat(invoice.get("vat_amount")).hasToString("11.970");
        assertThat(invoice.get("gross")).hasToString("500.000");
        assertThat(invoice.get("net_paid")).hasToString("425.000");
        assertThat(invoice.get("issuer_name")).isEqualTo("YouGC SARL");
        // aucun flux d'argent n'a changé : le séquestre reste équilibré et la commission est celle du séquestre
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("75");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void numbersFollowOneAnotherWithoutGap() throws Exception {
        configure(true);
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        escrow.release(UUID.fromString(s.bookingId), s.audioId);

        List<Integer> invoiceNumbers = documentsOf(paymentId).stream().filter(d -> d.get("kind").equals("COMMISSION_INVOICE"))
                .map(d -> Integer.parseInt(((String) d.get("number")).substring(8))).sorted().toList();
        assertThat(invoiceNumbers).hasSize(2);
        assertThat(invoiceNumbers.get(1)).isEqualTo(invoiceNumbers.get(0) + 1);
    }

    @Test
    void replayingTheIssueCreatesNothingMore() throws Exception {
        configure(true);
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        UUID paymentId = paymentIdOf(s.bookingId);
        UUID splitId = jdbc.queryForObject("SELECT id FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'", UUID.class, paymentId);

        assertThat(invoices.issueForSplit(splitId)).isZero();

        assertThat(documentsOf(paymentId)).hasSize(2);
    }

    @Test
    void documentsMissingBeforeInvoicingWasEnabledAreCaughtUp() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        UUID paymentId = paymentIdOf(s.bookingId);
        assertThat(documentsOf(paymentId)).isEmpty();

        configure(true);
        List<UUID> missing = invoices.missingSplitIds(500);
        UUID splitId = jdbc.queryForObject("SELECT id FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'", UUID.class, paymentId);
        assertThat(missing).contains(splitId);
        invoices.issueForSplit(splitId);

        assertThat(documentsOf(paymentId)).hasSize(2);
        assertThat(invoices.missingSplitIds(500)).doesNotContain(splitId);
    }

    @Test
    void withoutVatTheInvoiceCarriesNoTax() throws Exception {
        configure(true);
        settings.update(PlatformSettingsService.Keys.INVOICE_VAT_PERCENT, "0", null);
        Scenario s = scenario();
        payAndEscrow(s);

        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        Map<String, Object> invoice = documentsOf(paymentIdOf(s.bookingId)).stream()
                .filter(d -> d.get("kind").equals("COMMISSION_INVOICE")).findFirst().orElseThrow();
        assertThat(invoice.get("commission_ht")).hasToString("75.000");
        assertThat(invoice.get("vat_amount")).hasToString("0.000");
    }

    @Test
    void aDocumentCanNeverBeChangedOrDeleted() throws Exception {
        configure(true);
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        UUID paymentId = paymentIdOf(s.bookingId);

        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET commission_ttc = 1 WHERE payment_id = ?", paymentId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM invoices WHERE payment_id = ?", paymentId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
    }

    @Test
    void theCreatorReadsHisOwnDocumentsAndNobodyElseDoes() throws Exception {
        configure(true);
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        JsonNode mineList = mine(s.videographer);
        assertThat(mineList.get("content")).hasSize(2);
        assertThat(mine(s.audio).get("content")).isEmpty();
        assertThat(mine(s.brand).get("content")).isEmpty();
        String id = mineList.get("content").get(0).get("id").asText();

        var pdf = getJson("/api/v1/invoices/" + id + "/pdf", s.videographer.accessToken()).andExpect(status().isOk()).andReturn();
        assertThat(new String(pdf.getResponse().getContentAsByteArray(), 0, 4)).isEqualTo("%PDF");
        getJson("/api/v1/invoices/" + id + "/pdf", s.audio.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/invoices/" + id + "/pdf", s.brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/invoices/" + id + "/pdf", adminAccount().accessToken()).andExpect(status().isOk());
    }

    @Test
    void onlyAnAdminListsEveryDocument() throws Exception {
        configure(true);
        Scenario s = scenario();
        getJson("/api/v1/admin/invoices", s.videographer.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/invoices?kind=COMMISSION_INVOICE&year=2026", adminAccount().accessToken()).andExpect(status().isOk());
    }

    @Test
    void theBillingIdentityIsCopiedOntoTheDocumentAndLaterChangesDoNotRewriteIt() throws Exception {
        configure(true);
        Scenario s = scenario();
        getJson("/api/v1/me/billing-profile", s.videographer.accessToken()).andExpect(status().isNotFound());
        putJson("/api/v1/me/billing-profile", s.videographer.accessToken(),
                Map.of("legalName", "Léa Martin SUARL", "taxId", "7654321/B/N/000", "address", "Sfax", "country", "tn"))
                .andExpect(status().isOk());
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        putJson("/api/v1/me/billing-profile", s.videographer.accessToken(),
                Map.of("legalName", "Autre nom", "address", "Ailleurs", "country", "TN")).andExpect(status().isOk());

        Map<String, Object> invoice = documentsOf(paymentIdOf(s.bookingId)).get(0);
        assertThat(invoice.get("recipient_name")).isEqualTo("Léa Martin SUARL");
        assertThat(invoice.get("recipient_tax_id")).isEqualTo("7654321/B/N/000");
        assertThat(body(getJson("/api/v1/me/billing-profile", s.videographer.accessToken()).andExpect(status().isOk()))
                .get("country").asText()).isEqualTo("TN");
    }

    @Test
    void invoicingCannotBeEnabledWithoutTheIssuerIdentity() throws Exception {
        Account admin = adminAccount();
        perform(MockMvcRequestBuilders.put("/api/v1/admin/settings/invoicing_enabled"), admin.accessToken(), Map.of("value", "true"))
                .andExpect(status().isUnprocessableEntity());
        perform(MockMvcRequestBuilders.put("/api/v1/admin/settings/invoice_vat_percent"), admin.accessToken(), Map.of("value", "150"))
                .andExpect(status().isBadRequest());
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "YouGC SARL", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "1234567/A/M/000", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "Tunis", null);
        perform(MockMvcRequestBuilders.put("/api/v1/admin/settings/invoicing_enabled"), admin.accessToken(), Map.of("value", "true"))
                .andExpect(status().isOk());
    }
}
