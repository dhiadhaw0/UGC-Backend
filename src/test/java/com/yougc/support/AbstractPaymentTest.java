package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.yougc.util.StripeSignature;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Aides pour les scénarios de paiement : booking prêt à payer, webhooks signés, lecture du grand livre. */
public abstract class AbstractPaymentTest extends AbstractBookingTest {

    protected static final String WEBHOOK_SECRET = "whsec_test_secret";

    @Autowired
    protected JdbcTemplate jdbc;

    // ------------------------------------------------------------------ webhooks

    protected String eventJson(String eventId, String type, String objectJson) {
        return "{\"id\":\"" + eventId + "\",\"object\":\"event\",\"type\":\"" + type + "\",\"data\":{\"object\":" + objectJson + "}}";
    }

    protected String succeeded(String eventId, String paymentIntentId, long cents) {
        return eventJson(eventId, "payment_intent.succeeded", "{\"id\":\"" + paymentIntentId
                + "\",\"object\":\"payment_intent\",\"amount\":" + cents + ",\"amount_received\":" + cents + ",\"status\":\"succeeded\"}");
    }

    protected ResultActions webhook(String payload) throws Exception {
        return webhook(payload, StripeSignature.header(payload, WEBHOOK_SECRET, clock.instant().getEpochSecond()));
    }

    protected ResultActions webhook(String payload, String signatureHeader) throws Exception {
        var request = MockMvcRequestBuilders.post("/api/v1/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(payload);
        if (signatureHeader != null) {
            request.header("Stripe-Signature", signatureHeader);
        }
        return mvc.perform(request); // volontairement sans JWT : le webhook est authentifié par sa signature
    }

    protected String newEventId() {
        return "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    // ------------------------------------------------------------------ scénarios

    /** Tous les membres acceptent (le booking reste PENDING). */
    protected void everyoneAccepts(Scenario s) throws Exception {
        JsonNode b = booking(s.brand, s.bookingId);
        accept(s.videographer, s.bookingId, memberIdOf(b, "VIDEOGRAPHER", s.videographerId));
        accept(s.audio, s.bookingId, memberIdOf(b, "AUDIO", s.audioId));
    }

    protected JsonNode pay(Scenario s, String key) throws Exception {
        return body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay").header("Idempotency-Key", key),
                s.brand.accessToken(), null).andExpect(status().isOk()));
    }

    /** Acceptation, PaymentIntent, webhook payment_intent.succeeded : le paiement est en séquestre, le booking confirmé. */
    protected String payAndEscrow(Scenario s) throws Exception {
        everyoneAccepts(s);
        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), piId, 80_000)).andExpect(status().isOk());
        return piId;
    }

    protected JsonNode payment(Account who, String bookingId) throws Exception {
        return body(getJson("/api/v1/bookings/" + bookingId + "/payment", who.accessToken()).andExpect(status().isOk()));
    }

    protected UUID paymentIdOf(String bookingId) {
        return jdbc.queryForObject("SELECT id FROM payments WHERE booking_id = ? AND status <> 'FAILED'", UUID.class, UUID.fromString(bookingId));
    }

    // ------------------------------------------------------------------ grand livre

    /** DEBIT − CREDIT : doit toujours valoir 0. */
    protected BigDecimal ledgerImbalance(UUID paymentId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END), 0) "
                + "FROM ledger_entries WHERE payment_id = ?", BigDecimal.class, paymentId);
    }

    /** Solde d'un compte (DEBIT − CREDIT) : ESCROW = fonds en séquestre, CREATOR/PLATFORM/BRAND = ce qu'ils ont reçu. */
    protected BigDecimal ledgerBalance(UUID paymentId, String account) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END), 0) "
                + "FROM ledger_entries WHERE payment_id = ? AND account = ?", BigDecimal.class, paymentId, account);
    }

    protected int ledgerRows(UUID paymentId) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE payment_id = ?", Integer.class, paymentId);
    }

    protected String paymentStatus(UUID paymentId) {
        return jdbc.queryForObject("SELECT status FROM payments WHERE id = ?", String.class, paymentId);
    }

    // ------------------------------------------------------------------ appels Stripe reçus

    protected List<LoggedRequest> stripeCalls(String path) {
        return StripeStubs.calls(WIREMOCK, path);
    }

    protected Map<String, String> form(LoggedRequest request) {
        return StripeStubs.form(request);
    }
}
