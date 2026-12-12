package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pourboires et bonus : un paiement distinct, libéré aussitôt au créateur (sans séquestre), pour une réservation terminée.
 * Le grand livre reste équilibré ; un compte Stripe non prêt n'empêche jamais le webhook (le montant va au portefeuille).
 */
class GratuityIT extends AbstractPaymentTest {

    @Autowired
    PlatformSettingsService settings;

    @AfterEach
    void restore() {
        settings.update(PlatformSettingsService.Keys.GRATUITY_COMMISSION_PERCENT, "0", null);
    }

    /** Réservation payée puis terminée (statut posé directement : la livraison est testée ailleurs). */
    private Scenario completed() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", UUID.fromString(s.bookingId));
        return s;
    }

    private JsonNode tip(Scenario s, UUID creatorId, String amount, String key) throws Exception {
        return body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/gratuities").header("Idempotency-Key", key),
                s.brand.accessToken(), Map.of("creatorId", creatorId, "kind", "TIP", "amount", new BigDecimal(amount),
                        "message", "Merci !")).andExpect(status().isOk()));
    }

    private UUID gratuityPayment(JsonNode tip) {
        return UUID.fromString(tip.get("paymentId").asText());
    }

    @Test
    void aTipIsPaidAndReleasedAtOnceToTheCreator() throws Exception {
        Scenario s = completed();

        JsonNode tip = tip(s, s.videographerId, "20.00", "tip-1");

        assertThat(tip.get("clientSecret").asText()).isNotBlank();
        assertThat(tip.get("status").asText()).isEqualTo("PENDING");
        assertThat(body(getJson("/api/v1/gratuities/" + tip.get("gratuityId").asText(), s.brand.accessToken())).get("status").asText()).isEqualTo("PENDING");
        // même clé : même pourboire, pas de second paiement
        assertThat(tip(s, s.videographerId, "20.00", "tip-1").get("gratuityId").asText()).isEqualTo(tip.get("gratuityId").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM gratuities WHERE booking_id = ?", Integer.class, UUID.fromString(s.bookingId))).isEqualTo(1);

        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 2_000)).andExpect(status().isOk());

        UUID paymentId = gratuityPayment(tip);
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("20.00");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]"))).map(f -> f.get("amount"))).containsExactly("2000");
        JsonNode paid = body(getJson("/api/v1/gratuities/" + tip.get("gratuityId").asText(), s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(paid.get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("message").asText()).isEqualTo("Merci !");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'GRATUITY_RECEIVED'", Integer.class,
                s.videographer.userId())).isEqualTo(1);
        // le rejeu du webhook ne verse pas une seconde fois
        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 2_000)).andExpect(status().isOk());
        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]")))).hasSize(1);
        // la réservation, elle, n'a pas bougé
        assertThat(paymentStatus(paymentIdOf(s.bookingId))).isEqualTo("ESCROWED");
    }

    @Test
    void theTipAppearsInTheEarningsAndTheBookingList() throws Exception {
        Scenario s = completed();
        JsonNode tip = tip(s, s.videographerId, "20.00", "tip-e");
        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 2_000)).andExpect(status().isOk());

        JsonNode earnings = body(getJson("/api/v1/creators/me/earnings", s.videographer.accessToken()).andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode item : earnings.get("items").get("content")) {
            if ("GRATUITY".equals(item.get("source").asText())) {
                found = true;
                assertThat(item.get("netAmount").decimalValue()).isEqualByComparingTo("20.00");
            }
        }
        assertThat(found).isTrue();
        assertThat(body(getJson("/api/v1/bookings/" + s.bookingId + "/gratuities", s.brand.accessToken())).get(0).get("status").asText()).isEqualTo("PAID");
        // un autre créateur de l'équipe ne voit pas le pourboire de son collègue
        assertThat(body(getJson("/api/v1/bookings/" + s.bookingId + "/gratuities", s.audio.accessToken()))).isEmpty();
        getJson("/api/v1/gratuities/" + tip.get("gratuityId").asText(), s.audio.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void theCommissionIsASettingAndDefaultsToZero() throws Exception {
        settings.update(PlatformSettingsService.Keys.GRATUITY_COMMISSION_PERCENT, "10", null);
        Scenario s = completed();
        JsonNode tip = tip(s, s.videographerId, "20.00", "tip-c");

        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 2_000)).andExpect(status().isOk());

        UUID paymentId = gratuityPayment(tip);
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("2.00");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("18.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void aCreatorWithoutAReadyStripeAccountIsCreditedInTheWalletAndTheWebhookStillSucceeds() throws Exception {
        Scenario s = completed();
        testData.setPayouts(s.videographerId, false);
        JsonNode tip = tip(s, s.videographerId, "20.00", "tip-w");

        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 2_000)).andExpect(status().isOk());

        UUID paymentId = gratuityPayment(tip);
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM wallet_entries WHERE creator_id = ?", BigDecimal.class, s.videographerId))
                .isEqualByComparingTo("20.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]")))).isEmpty();
    }

    @Test
    void theRulesOfATipAreEnforced() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        String url = "/api/v1/bookings/" + s.bookingId + "/gratuities";
        Map<String, Object> body = Map.of("creatorId", s.videographerId, "kind", "BONUS", "amount", new BigDecimal("10"));

        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g1"), s.brand.accessToken(), body)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_NOT_COMPLETED"));
        jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", UUID.fromString(s.bookingId));
        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g2"), s.brand.accessToken(),
                Map.of("creatorId", s.videographerSpareId, "kind", "TIP", "amount", new BigDecimal("10")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREATOR_NOT_IN_BOOKING"));
        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g3"), s.brand.accessToken(),
                Map.of("creatorId", s.videographerId, "kind", "TIP", "amount", new BigDecimal("10.005")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_PRECISION_INVALID"));
        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g4"), s.brand.accessToken(),
                Map.of("creatorId", s.videographerId, "kind", "TIP", "amount", new BigDecimal("0")))
                .andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g5"), s.videographer.accessToken(), body)
                .andExpect(status().isForbidden());
        Account other = registerBrand("Other");
        perform(MockMvcRequestBuilders.post(url).header("Idempotency-Key", "g6"), other.accessToken(), body)
                .andExpect(status().isNotFound());
        perform(MockMvcRequestBuilders.post(url), s.brand.accessToken(), body).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM gratuities WHERE booking_id = ?", Integer.class, UUID.fromString(s.bookingId))).isZero();
    }

    @Test
    void aCanceledPaymentAbandonsTheTip() throws Exception {
        Scenario s = completed();
        JsonNode tip = tip(s, s.videographerId, "20.00", "tip-x");

        webhook(eventJson(newEventId(), "payment_intent.canceled", "{\"id\":\"" + tip.get("paymentIntentId").asText()
                + "\",\"object\":\"payment_intent\",\"status\":\"canceled\"}")).andExpect(status().isOk());

        assertThat(paymentStatus(gratuityPayment(tip))).isEqualTo("FAILED");
        assertThat(body(getJson("/api/v1/gratuities/" + tip.get("gratuityId").asText(), s.brand.accessToken())).get("status").asText()).isEqualTo("FAILED");
        // la marque peut en refaire un avec une nouvelle clé
        assertThat(tip(s, s.videographerId, "20.00", "tip-y").get("gratuityId").asText()).isNotEqualTo(tip.get("gratuityId").asText());
    }
}
