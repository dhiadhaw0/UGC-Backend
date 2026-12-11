package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * L'argent en dinars (TND, 3 décimales) de bout en bout : encaissement, séquestre, libération, grand livre.
 * Les montants ont des millimes (500,125 + 300,250) : rien ne doit être arrondi à 2 décimales en route, et
 * Stripe doit recevoir des millimes, pas des centimes.
 */
class TndMoneyIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    /** Le scénario habituel (500 € + 300 €), converti en TND avec des millimes avant le paiement. */
    private Scenario dinarScenario() throws Exception {
        Scenario s = scenario();
        UUID booking = UUID.fromString(s.bookingId);
        jdbc.update("UPDATE bookings SET currency = 'TND', total_cost = 800.375, platform_fee = 120.056 WHERE id = ?", booking);
        jdbc.update("UPDATE booking_members SET rate = 500.125 WHERE booking_id = ? AND creator_id = ?", booking, s.videographerId);
        jdbc.update("UPDATE booking_members SET rate = 300.250 WHERE booking_id = ? AND creator_id = ?", booking, s.audioId);
        return s;
    }

    @Test
    void stripeIsAskedForMillimesInDinarsAndTheWebhookAmountIsCheckedInMillimes() throws Exception {
        Scenario s = dinarScenario();
        everyoneAccepts(s);

        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();

        var intents = stripeCalls("/v1/payment_intents");
        assertThat(intents).hasSize(1);
        assertThat(form(intents.get(0))).containsEntry("amount", "800375").containsEntry("currency", "tnd");

        // un montant reçu en centimes (80 037) ne correspond pas : refus, rien n'est mis en séquestre
        webhook(succeeded(newEventId(), piId, 80_037)).andExpect(status().is5xxServerError());
        assertThat(paymentStatus(paymentIdOf(s.bookingId))).isEqualTo("PENDING");

        webhook(succeeded(newEventId(), piId, 800_375)).andExpect(status().isOk());
        UUID paymentId = paymentIdOf(s.bookingId);
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("800.375");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void releasingADinarShareKeepsTheMillimesAndTheLedgerBalanced() throws Exception {
        Scenario s = dinarScenario();
        everyoneAccepts(s);
        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), piId, 800_375)).andExpect(status().isOk());
        UUID paymentId = paymentIdOf(s.bookingId);

        EscrowService.ReleaseResult result = escrow.release(UUID.fromString(s.bookingId), s.videographerId);

        // 500,125 × 15 % = 75,01875 → 75,019 (au millime) ; net 425,106
        assertThat(result.released()).isTrue();
        assertThat(result.platformFee()).isEqualByComparingTo("75.019");
        assertThat(result.netAmount()).isEqualByComparingTo("425.106");
        var transfers = stripeCalls("/v1/transfers");
        assertThat(transfers).hasSize(1);
        assertThat(form(transfers.get(0))).containsEntry("amount", "425106").containsEntry("currency", "tnd");

        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("300.250");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425.106");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("75.019");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void aPartialRefundInDinarsIsSentInMillimesAndTooManyDecimalsAreRefused() throws Exception {
        Scenario s = dinarScenario();
        everyoneAccepts(s);
        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), piId, 800_375)).andExpect(status().isOk());
        var admin = adminAccount();

        JsonNode refund = body(perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/bookings/" + s.bookingId + "/refund").header("Idempotency-Key", "refund-" + UUID.randomUUID()),
                admin.accessToken(), Map.of("amount", new BigDecimal("100.125"), "reason", "Geste commercial"))
                .andExpect(status().isOk()));

        assertThat(refund.get("amount").decimalValue()).isEqualByComparingTo("100.125");
        var refunds = stripeCalls("/v1/refunds");
        assertThat(refunds).hasSize(1);
        assertThat(form(refunds.get(0))).containsEntry("amount", "100125");
        assertThat(ledgerImbalance(paymentIdOf(s.bookingId))).isEqualByComparingTo("0");

        // 4 décimales : refusé (jamais arrondi), rien de plus n'est envoyé à Stripe
        perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/bookings/" + s.bookingId + "/refund").header("Idempotency-Key", "refund-" + UUID.randomUUID()),
                admin.accessToken(), Map.of("amount", new BigDecimal("1.0001"), "reason", "x"))
                .andExpect(status().is4xxClientError());
        assertThat(stripeCalls("/v1/refunds")).hasSize(1);
    }
}
