package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Portefeuille du créateur : un créateur « WALLET » n'est pas viré à la libération, son solde est crédité (une seule
 * fois) ; il demande un retrait (une seule demande ouverte), l'admin le marque payé ou le refuse (le solde est rendu).
 */
class WalletIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    @Autowired
    WalletService wallet;

    @Autowired
    PayoutAccountService payouts;

    @Autowired
    PlatformSettingsService settings;

    @AfterEach
    void restore() {
        settings.update(PlatformSettingsService.Keys.WALLET_MIN_WITHDRAWAL, "0", null);
    }

    private static final String BASE = "/api/v1/creators/me/wallet";

    private Scenario walletScenario() throws Exception {
        Scenario s = scenario();
        jdbc.update("UPDATE creators SET payout_mode = 'WALLET' WHERE id = ?", s.videographerId);
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId); // 500 − 15 % = 425
        return s;
    }

    private void bankAccount(Account creator) throws Exception {
        putJson(BASE + "/bank-account", creator.accessToken(),
                Map.of("holderName", "Sami Ben Ali", "bankName", "BIAT", "accountNumber", "TN59 1000 6035 1835 9847 8831"))
                .andExpect(status().isOk());
    }

    private JsonNode withdraw(Account creator, String amount, String key) throws Exception {
        return body(perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", key),
                creator.accessToken(), Map.of("amount", new BigDecimal(amount))).andExpect(status().isOk()));
    }

    private int notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Integer.class, userId, type);
    }

    @Test
    void aWalletCreatorIsCreditedInsteadOfTransferred() throws Exception {
        Scenario s = walletScenario();
        UUID paymentId = paymentIdOf(s.bookingId);

        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> s.videographerId.toString().equals(f.get("metadata[creator_id]")))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM wallet_entries WHERE creator_id = ?", BigDecimal.class, s.videographerId))
                .isEqualByComparingTo("425.00");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT stripe_transfer_id FROM payment_splits WHERE payment_id = ? AND creator_id = ?",
                String.class, paymentId, s.videographerId)).isNull();

        JsonNode view = body(getJson(BASE, s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(view.get("payoutMode").asText()).isEqualTo("WALLET");
        assertThat(view.get("balances").get(0).get("available").decimalValue()).isEqualByComparingTo("425.00");
        assertThat(view.get("balances").get(0).get("pending").decimalValue()).isEqualByComparingTo("0");
        JsonNode entries = body(getJson(BASE + "/entries", s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(entries.get("content")).hasSize(1);
        assertThat(entries.get("content").get(0).get("kind").asText()).isEqualTo("CREDIT_RELEASE");
    }

    @Test
    void creditingTheSameShareTwiceChangesNothing() throws Exception {
        Scenario s = walletScenario();
        UUID splitId = jdbc.queryForObject("SELECT id FROM payment_splits WHERE creator_id = ? AND status = 'RELEASED'", UUID.class, s.videographerId);

        wallet.credit(s.videographerId, splitId, new BigDecimal("425.00"), "EUR", "again");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM wallet_entries WHERE creator_id = ?", Integer.class, s.videographerId)).isEqualTo(1);
    }

    @Test
    void aStripeCreatorIsStillTransferred() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> s.videographerId.toString().equals(f.get("metadata[creator_id]")))).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wallet_entries WHERE creator_id = ?", Integer.class, s.videographerId)).isZero();
    }

    @Test
    void theWithholdingAppliesToTheCreditedAmount() throws Exception {
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "YouGC SARL", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "1234567/A/M/000", null);
        settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "Tunis", null);
        settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, "true", null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_PERCENT, "10", null);
        settings.update(PlatformSettingsService.Keys.WITHHOLDING_ENABLED, "true", null);
        try {
            Scenario s = walletScenario(); // 425 − 10 % = 382.50
            assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM wallet_entries WHERE creator_id = ?", BigDecimal.class, s.videographerId))
                    .isEqualByComparingTo("382.50");
            assertThat(ledgerBalance(paymentIdOf(s.bookingId), "TAX")).isEqualByComparingTo("42.50");
        } finally {
            settings.update(PlatformSettingsService.Keys.WITHHOLDING_ENABLED, "false", null);
            settings.update(PlatformSettingsService.Keys.WITHHOLDING_PERCENT, "0", null);
            settings.update(PlatformSettingsService.Keys.INVOICING_ENABLED, "false", null);
            settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME, "", null);
            settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID, "", null);
            settings.update(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS, "", null);
        }
    }

    @Test
    void theLedgerOfTheWalletCannotBeEdited() throws Exception {
        Scenario s = walletScenario();

        assertThatThrownBy(() -> jdbc.update("UPDATE wallet_entries SET amount = 1 WHERE creator_id = ?", s.videographerId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM wallet_entries WHERE creator_id = ?", s.videographerId))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theAdminExportsWithdrawalsAsCsvWithoutTheFullAccountNumber() throws Exception {
        Scenario s = walletScenario();
        Account admin = adminAccount();
        bankAccount(s.videographer);
        String id = withdraw(s.videographer, "100.00", "wd-csv").get("id").asText();

        var response = getJson("/api/v1/admin/withdrawals/export?status=REQUESTED", admin.accessToken()).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("withdrawals.csv")))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        String csv = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(csv).startsWith("id,createdAt,decidedAt,status,creator,amount,currency,holder,bank,accountLast4,reference,note");
        assertThat(csv).contains(id).contains("REQUESTED").contains("8831");
        assertThat(csv).as("jamais le numéro complet dans un fichier qui circule").doesNotContain("TN5910006035183598478831");
        getJson("/api/v1/admin/withdrawals/export", s.videographer.accessToken()).andExpect(status().isForbidden());
    }

    @Test
    void aWithdrawalHoldsTheAmountAndTheAdminMarksItPaid() throws Exception {
        Scenario s = walletScenario();
        Account admin = adminAccount();
        bankAccount(s.videographer);

        JsonNode w = withdraw(s.videographer, "100.00", "wd-1");

        assertThat(w.get("status").asText()).isEqualTo("REQUESTED");
        assertThat(notifications(admin.userId(), "WITHDRAWAL_REQUESTED")).as("l'admin est prévenu de la demande").isEqualTo(1);
        assertThat(w.get("accountLast4").asText()).isEqualTo("8831");
        assertThat(w.has("accountNumber") && !w.get("accountNumber").isNull()).as("le créateur ne relit jamais le numéro").isFalse();
        JsonNode view = body(getJson(BASE, s.videographer.accessToken()));
        assertThat(view.get("balances").get(0).get("available").decimalValue()).isEqualByComparingTo("325.00");
        assertThat(view.get("balances").get(0).get("pending").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(view.get("openWithdrawal").get("id").asText()).isEqualTo(w.get("id").asText());
        assertThat(view.get("bankAccount").get("accountLast4").asText()).isEqualTo("8831");
        assertThat(jdbc.queryForObject("SELECT account_encrypted FROM wallet_bank_accounts WHERE creator_id = ?", String.class, s.videographerId))
                .doesNotContain("TN59").as("chiffré en base");

        // même clé : même demande ; une autre demande est refusée tant que celle-ci est ouverte
        assertThat(withdraw(s.videographer, "100.00", "wd-1").get("id").asText()).isEqualTo(w.get("id").asText());
        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", "wd-2"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("10"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WITHDRAWAL_ALREADY_OPEN"));

        // l'admin voit le compte en clair et marque payé
        JsonNode queue = body(getJson("/api/v1/admin/withdrawals?status=REQUESTED", admin.accessToken()).andExpect(status().isOk()));
        assertThat(queue.get("content").get(0).get("accountNumber").asText()).isEqualTo("TN5910006035183598478831");
        perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + w.get("id").asText() + "/paid"), admin.accessToken(),
                Map.of("reference", " ")).andExpect(status().isBadRequest());
        JsonNode paid = body(perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + w.get("id").asText() + "/paid"),
                admin.accessToken(), Map.of("reference", "VIR-2026-0042")).andExpect(status().isOk()));
        assertThat(paid.get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("reference").asText()).isEqualTo("VIR-2026-0042");
        assertThat(notifications(s.videographer.userId(), "WITHDRAWAL_PAID")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'WITHDRAWAL_PAID' AND entity_id = ?", Integer.class,
                UUID.fromString(w.get("id").asText()))).isEqualTo(1);

        // payée : le solde reste à 325, plus rien à annuler, plus de double traitement
        assertThat(body(getJson(BASE, s.videographer.accessToken())).get("balances").get(0).get("available").decimalValue()).isEqualByComparingTo("325.00");
        postJson(BASE + "/withdrawals/" + w.get("id").asText() + "/cancel", s.videographer.accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WITHDRAWAL_NOT_OPEN"));
        perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + w.get("id").asText() + "/reject"), admin.accessToken(),
                Map.of("reason", "trop tard")).andExpect(status().isConflict());
        // et une nouvelle demande est de nouveau possible
        withdraw(s.videographer, "50.00", "wd-3");
    }

    @Test
    void aRejectedWithdrawalReturnsTheAmount() throws Exception {
        Scenario s = walletScenario();
        Account admin = adminAccount();
        bankAccount(s.videographer);
        JsonNode w = withdraw(s.videographer, "200.00", "wd-r");

        JsonNode rejected = body(perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + w.get("id").asText() + "/reject"),
                admin.accessToken(), Map.of("reason", "RIB incorrect")).andExpect(status().isOk()));

        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("adminNote").asText()).isEqualTo("RIB incorrect");
        JsonNode view = body(getJson(BASE, s.videographer.accessToken()));
        assertThat(view.get("balances").get(0).get("available").decimalValue()).isEqualByComparingTo("425.00");
        assertThat(view.get("balances").get(0).get("pending").decimalValue()).isEqualByComparingTo("0");
        assertThat(view.hasNonNull("openWithdrawal")).isFalse();
        assertThat(notifications(s.videographer.userId(), "WITHDRAWAL_REJECTED")).isEqualTo(1);
    }

    @Test
    void theCreatorCancelsAnOpenWithdrawalAndNobodyElseCan() throws Exception {
        Scenario s = walletScenario();
        bankAccount(s.videographer);
        JsonNode w = withdraw(s.videographer, "100.00", "wd-c");

        postJson(BASE + "/withdrawals/" + w.get("id").asText() + "/cancel", s.audio.accessToken(), null).andExpect(status().isNotFound());
        postJson(BASE + "/withdrawals/" + w.get("id").asText() + "/cancel", s.brand.accessToken(), null).andExpect(status().isForbidden());
        JsonNode cancelled = body(postJson(BASE + "/withdrawals/" + w.get("id").asText() + "/cancel", s.videographer.accessToken(), null)
                .andExpect(status().isOk()));

        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(body(getJson(BASE, s.videographer.accessToken())).get("balances").get(0).get("available").decimalValue()).isEqualByComparingTo("425.00");
        // la demande et son retour n'existent qu'une fois
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wallet_entries WHERE withdrawal_id = ?", Integer.class,
                UUID.fromString(w.get("id").asText()))).isEqualTo(2);
    }

    @Test
    void theRulesOfAWithdrawalAreEnforced() throws Exception {
        Scenario s = walletScenario();
        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", "k0"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("10"))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BANK_ACCOUNT_REQUIRED"));
        putJson(BASE + "/bank-account", s.videographer.accessToken(),
                Map.of("holderName", "Sami", "accountNumber", "12"))
                .andExpect(status().isBadRequest());
        putJson(BASE + "/bank-account", s.videographer.accessToken(),
                Map.of("holderName", "Sami", "accountNumber", "not a bank account!"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BANK_ACCOUNT_INVALID"));
        bankAccount(s.videographer);

        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", "k1"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("425.01"))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", "k2"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("10.005"))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AMOUNT_PRECISION_INVALID"));
        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("10"))).andExpect(status().isBadRequest());

        settings.update(PlatformSettingsService.Keys.WALLET_MIN_WITHDRAWAL, "50", null);
        perform(MockMvcRequestBuilders.post(BASE + "/withdrawals").header("Idempotency-Key", "k3"), s.videographer.accessToken(),
                Map.of("amount", new BigDecimal("49.99"))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WITHDRAWAL_BELOW_MINIMUM"));
        withdraw(s.videographer, "50.00", "k4");
    }

    @Test
    void onlyACreatorHasAWalletAndOnlyAnAdminHandlesWithdrawals() throws Exception {
        Scenario s = walletScenario();
        getJson(BASE, s.brand.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/withdrawals", s.videographer.accessToken()).andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + UUID.randomUUID() + "/paid"), s.videographer.accessToken(),
                Map.of("reference", "x")).andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post("/api/v1/admin/withdrawals/" + UUID.randomUUID() + "/paid"), adminAccount().accessToken(),
                Map.of("reference", "x")).andExpect(status().isNotFound());
    }

    @Test
    void switchingBackToStripeNeedsAReadyAccountAndAWalletCreatorNeedsNone() throws Exception {
        Scenario s = scenario();
        testData.setPayouts(s.videographerId, false);
        assertThat(wallet.isWalletMode(s.videographerId)).isFalse();
        assertThat(payouts.isPayable(s.videographerId)).isFalse();

        putJson(BASE + "/payout-mode", s.videographer.accessToken(), Map.of("mode", "WALLET")).andExpect(status().isOk())
                .andExpect(jsonPath("$.payoutMode").value("WALLET"));
        assertThat(payouts.isPayable(s.videographerId)).as("sans compte Stripe, mais en portefeuille").isTrue();

        putJson(BASE + "/payout-mode", s.videographer.accessToken(), Map.of("mode", "STRIPE"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("STRIPE_ACCOUNT_NOT_READY"));
        testData.setPayouts(s.videographerId, true);
        putJson(BASE + "/payout-mode", s.videographer.accessToken(), Map.of("mode", "STRIPE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.payoutMode").value("STRIPE")).andExpect(jsonPath("$.stripeReady").value(true));
    }

    @Test
    void theSettingsOfTheWalletAreValidated() throws Exception {
        Account admin = adminAccount();
        String put = "/api/v1/admin/settings/";
        perform(MockMvcRequestBuilders.put(put + "wallet_min_withdrawal"), admin.accessToken(), Map.of("value", "-1")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "wallet_min_withdrawal"), admin.accessToken(), Map.of("value", "abc")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "gratuity_commission_percent"), admin.accessToken(), Map.of("value", "101")).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.put(put + "wallet_min_withdrawal"), admin.accessToken(), Map.of("value", "20")).andExpect(status().isOk());
    }
}
