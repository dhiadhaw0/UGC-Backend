package com.yougc.service;

import com.github.tomakehurst.wiremock.http.Fault;
import com.yougc.support.AbstractAiTest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Métriques Micrometer (paiements, Stripe, webhooks, IA), circuit breaker Stripe, contrôle du grand livre. */
class MetricsIT extends AbstractAiTest {

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private LedgerAuditService ledgerAudit;

    private double count(String name, String... tags) {
        Counter c = meters.find(name).tags(tags).counter();
        return c == null ? 0 : c.count();
    }

    private long timerCount(String name, String... tags) {
        Timer t = meters.find(name).tags(tags).timer();
        return t == null ? 0 : t.count();
    }

    // ------------------------------------------------------------------ paiements

    @Test
    void paymentEventsAreCountedForBookingsAndCampaigns() throws Exception {
        double escrowedBefore = count("yougc.payments", "event", "escrowed", "scope", "booking");
        double releasedBefore = count("yougc.payments", "event", "released", "scope", "booking");
        Scenario s = escrowedScenario();
        assertThat(count("yougc.payments", "event", "escrowed", "scope", "booking")).isEqualTo(escrowedBefore + 1);
        uploadAndSubmit(s.videographer, s.bookingId);
        approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isOk());
        assertThat(count("yougc.payments", "event", "released", "scope", "booking")).isEqualTo(releasedBefore + 1);

        double campaignReleased = count("yougc.payments", "event", "released", "scope", "campaign");
        double campaignFunded = count("yougc.payments", "event", "escrowed", "scope", "campaign");
        FundedCampaign f = fundedCampaign(3, 100, false);
        assertThat(count("yougc.payments", "event", "escrowed", "scope", "campaign")).isEqualTo(campaignFunded + 1);
        approveContent(f.brand(), deliver(f.participants().get(0), "FINAL")).andExpect(status().isOk());
        assertThat(count("yougc.payments", "event", "released", "scope", "campaign")).isEqualTo(campaignReleased + 1);

        double refunded = count("yougc.payments", "event", "refunded", "scope", "campaign");
        postJson("/api/v1/ugc/campaigns/" + f.id() + "/cancel", f.brand().accessToken(), null).andExpect(status().isOk());
        assertThat(count("yougc.payments", "event", "refunded", "scope", "campaign")).isEqualTo(refunded + 1);
        assertThat(meters.find("yougc.payments.refunded.amount").tag("scope", "campaign").summary().totalAmount()).isPositive();
    }

    // ------------------------------------------------------------------ webhooks

    @Test
    void webhooksAreCountedByOutcome() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        String pi = pay(s, "k-" + UUID.randomUUID()).get("paymentIntentId").asText();
        double processed = count("yougc.stripe.webhooks", "outcome", "processed", "type", "payment_intent.succeeded");
        double duplicate = count("yougc.stripe.webhooks", "outcome", "duplicate", "type", "payment_intent.succeeded");
        double invalid = count("yougc.stripe.webhooks", "outcome", "invalid_signature", "type", "unknown");
        double failed = count("yougc.stripe.webhooks", "outcome", "failed", "type", "payment_intent.succeeded");

        String event = succeeded(newEventId(), pi, 80_000);
        webhook(event).andExpect(status().isOk());
        webhook(event).andExpect(status().isOk()); // rejeu
        webhook(succeeded(newEventId(), pi, 80_000), "t=1,v1=deadbeef").andExpect(status().isBadRequest());

        assertThat(count("yougc.stripe.webhooks", "outcome", "processed", "type", "payment_intent.succeeded")).isEqualTo(processed + 1);
        assertThat(count("yougc.stripe.webhooks", "outcome", "duplicate", "type", "payment_intent.succeeded")).isEqualTo(duplicate + 1);
        assertThat(count("yougc.stripe.webhooks", "outcome", "invalid_signature", "type", "unknown")).isEqualTo(invalid + 1);

        // un montant inattendu fait échouer le traitement (Stripe réessaiera) : c'est ce compteur qui déclenche l'alerte
        testData.clearCreators();
        Scenario other = scenario();
        everyoneAccepts(other);
        String otherPi = pay(other, "k-" + UUID.randomUUID()).get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), otherPi, 1_234)).andExpect(status().is5xxServerError());
        assertThat(count("yougc.stripe.webhooks", "outcome", "failed", "type", "payment_intent.succeeded")).isEqualTo(failed + 1);
    }

    // ------------------------------------------------------------------ Stripe : latence, issues et circuit breaker

    @Test
    void stripeCallsAreTimedByOperationAndOutcome() throws Exception {
        long success = timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "success");
        Scenario s = scenario();
        everyoneAccepts(s);
        pay(s, "k-" + UUID.randomUUID());
        assertThat(timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "success")).isEqualTo(success + 1);

        // refus de Stripe (4xx) : compté « rejected », jamais une panne
        testData.clearCreators();
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1)
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"message\":\"Invalid amount\"}}")));
        long rejected = timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "rejected");
        Scenario other = scenario();
        everyoneAccepts(other);
        perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bookings/" + other.bookingId + "/pay")
                .header("Idempotency-Key", "k-" + UUID.randomUUID()), other.brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_REJECTED"));
        assertThat(timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "rejected")).isEqualTo(rejected + 1);
        assertThat(breakers.circuitBreaker("stripe").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void theStripeCircuitOpensAfterRepeatedOutagesAndFailsFast() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1).willReturn(aResponse().withStatus(500).withBody("{}")));
        long unavailable = timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "unavailable");

        // 10 appels en échec (fenêtre minimale) ouvrent le circuit ; la base n'est pas modifiée par un paiement qui échoue
        for (int i = 0; i < 10; i++) {
            perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay")
                    .header("Idempotency-Key", "k-" + UUID.randomUUID()), s.brand.accessToken(), null)
                    .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_UNAVAILABLE"));
        }
        assertThat(timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "unavailable")).isEqualTo(unavailable + 10);
        assertThat(breakers.circuitBreaker("stripe").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE booking_id = ?", Integer.class, UUID.fromString(s.bookingId))).isZero();

        int callsBefore = stripeCalls("/v1/payment_intents").size();
        long openBefore = timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "circuit_open");
        long started = System.currentTimeMillis();
        perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay")
                .header("Idempotency-Key", "k-" + UUID.randomUUID()), s.brand.accessToken(), null)
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_UNAVAILABLE"));
        assertThat(System.currentTimeMillis() - started).isLessThan(1_000); // échec immédiat, aucune attente de timeout
        assertThat(stripeCalls("/v1/payment_intents")).hasSize(callsBefore); // Stripe n'est plus appelé
        assertThat(timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "circuit_open")).isEqualTo(openBefore + 1);

        // Stripe revient : le circuit se referme et le paiement aboutit
        WIREMOCK.resetAll();
        com.yougc.support.StripeStubs.install(WIREMOCK);
        breakers.circuitBreaker("stripe").transitionToHalfOpenState();
        pay(s, "k-" + UUID.randomUUID());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE booking_id = ?", Integer.class, UUID.fromString(s.bookingId))).isEqualTo(1);
    }

    @Test
    void aDroppedStripeConnectionIsAnOutageToo() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        long unavailable = timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "unavailable");
        perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay")
                .header("Idempotency-Key", "k-" + UUID.randomUUID()), s.brand.accessToken(), null).andExpect(status().isBadGateway());
        assertThat(timerCount("yougc.stripe.calls", "operation", "payment_intents", "outcome", "unavailable")).isEqualTo(unavailable + 1);
    }

    @Test
    void stripeOperationNamesHaveNoIdentifiers() {
        assertThat(StripeGateway.operationOf("/v1/payment_intents")).isEqualTo("payment_intents");
        assertThat(StripeGateway.operationOf("/v1/payment_intents/pi_123")).isEqualTo("payment_intents");
        assertThat(StripeGateway.operationOf("/v1/payment_intents/pi_123/cancel")).isEqualTo("payment_intents.cancel");
        assertThat(StripeGateway.operationOf("/v1/accounts/acct_9?expand=x")).isEqualTo("accounts");
        assertThat(StripeGateway.operationOf("/v1/transfers")).isEqualTo("transfers");
    }

    // ------------------------------------------------------------------ IA

    @Test
    void aiScoringIsMeasuredWithItsSourceAndCacheHits() throws Exception {
        ugcCreators(4, 100, 20_000);
        Account brand = registerBrand("Metered");
        String id = createCampaign(brand, 3, 600, false);
        enableAi(true);

        stubScoreOk();
        double ai = count("yougc.ai.scoring", "source", "AI");
        double miss = count("yougc.ai.cache", "result", "miss");
        double hit = count("yougc.ai.cache", "result", "hit");
        long ok = timerCount("yougc.ai.requests", "name", "ai-score", "outcome", "ok");
        shortlist(brand, id);
        shortlist(brand, id); // 2e lecture : servie par le cache
        assertThat(count("yougc.ai.scoring", "source", "AI")).isEqualTo(ai + 2);
        assertThat(count("yougc.ai.cache", "result", "miss")).isEqualTo(miss + 4);
        assertThat(count("yougc.ai.cache", "result", "hit")).isEqualTo(hit + 4);
        assertThat(timerCount("yougc.ai.requests", "name", "ai-score", "outcome", "ok")).isEqualTo(ok + 1);

        stubScoreStatus(500);
        String other = createCampaign(brand, 3, 600, false); // autre campagne : rien en cache
        double rules = count("yougc.ai.scoring", "source", "RULES");
        long unavailable = timerCount("yougc.ai.requests", "name", "ai-score", "outcome", "unavailable");
        shortlist(brand, other);
        assertThat(count("yougc.ai.scoring", "source", "RULES")).isEqualTo(rules + 1);
        assertThat(timerCount("yougc.ai.requests", "name", "ai-score", "outcome", "unavailable")).isEqualTo(unavailable + 1);
    }

    // ------------------------------------------------------------------ grand livre

    @Test
    void theLedgerAuditSeesBalancedLedgersAndRaisesTheAlertOnAnImbalance() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        List<UUID> before = ledgerAudit.audit();
        assertThat(before).doesNotContain(paymentId);

        // une écriture isolée (jamais produite par le code : il pose toujours deux lignes) casse l'équilibre de ce paiement
        jdbc.update("INSERT INTO ledger_entries (payment_id, account, direction, amount, currency, memo) VALUES (?, 'ESCROW', 'CREDIT', 5.00, 'EUR', 'test imbalance')",
                paymentId);
        List<UUID> after = ledgerAudit.audit();
        assertThat(after).contains(paymentId);
        assertThat(meters.find("yougc.ledger.unbalanced.payments").gauge().value()).isEqualTo(after.size()).isPositive();
        assertThat(ledgerImbalance(paymentId)).isNotEqualByComparingTo("0");
    }

    @Test
    void metricsExposeTheBusinessCountersToAdmins() throws Exception {
        escrowedScenario();
        getJson("/actuator/prometheus", adminAccount().accessToken()).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("yougc_payments_total{event=\"escrowed\",scope=\"booking\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("yougc_stripe_calls_seconds_count")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("http_server_requests_seconds_count")));
    }
}
