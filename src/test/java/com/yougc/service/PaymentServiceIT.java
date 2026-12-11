package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.yougc.event.BookingEvents;
import com.yougc.event.PaymentEvents;
import com.yougc.support.AbstractPaymentTest;
import com.yougc.util.StripeSignature;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /bookings/{id}/pay, webhook payment_intent.succeeded, mise en séquestre, idempotence, résilience. */
class PaymentServiceIT extends AbstractPaymentTest {

    // ------------------------------------------------------------------ POST /bookings/{id}/pay

    @Test
    void aBookingCannotBePaidBeforeEveryMemberAccepted() throws Exception {
        Scenario s = scenario();
        JsonNode b = booking(s.brand, s.bookingId);
        accept(s.videographer, s.bookingId, memberIdOf(b, "VIDEOGRAPHER", s.videographerId)); // l'audio n'a pas répondu

        perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay").header("Idempotency-Key", "k1"),
                s.brand.accessToken(), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_READY_FOR_PAYMENT"));

        assertThat(stripeCalls("/v1/payment_intents")).isEmpty(); // aucun appel à Stripe
        getJson("/api/v1/bookings/" + s.bookingId + "/payment", s.brand.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void payingRequiresAnIdempotencyKeyTheOwningBrandAndAuthentication() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        Account other = registerBrand("Other");
        String path = "/api/v1/bookings/" + s.bookingId + "/pay";

        postJson(path, s.brand.accessToken(), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), s.videographer.accessToken(), null)
                .andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), other.accessToken(), null)
                .andExpect(status().isNotFound());
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), null, null)
                .andExpect(status().isUnauthorized());
        assertThat(stripeCalls("/v1/payment_intents")).isEmpty();
    }

    @Test
    void payCreatesAPaymentIntentForTheBookingTotalAndReturnsTheClientSecret() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);

        JsonNode view = pay(s, "pay-1");

        assertThat(view.get("clientSecret").asText()).startsWith("cs_");
        assertThat(view.get("paymentIntentId").asText()).startsWith("pi_");
        assertThat(view.get("amount").decimalValue()).isEqualByComparingTo("800");
        assertThat(view.get("status").asText()).isEqualTo("PENDING");

        var calls = stripeCalls("/v1/payment_intents");
        assertThat(calls).hasSize(1);
        var form = form(calls.get(0));
        assertThat(form).containsEntry("amount", "80000").containsEntry("currency", "eur")
                .containsEntry("transfer_group", "booking_" + s.bookingId)
                .containsEntry("metadata[booking_id]", s.bookingId)
                .containsEntry("automatic_payment_methods[enabled]", "true");
        assertThat(calls.get(0).getHeader("Authorization")).isEqualTo("Bearer sk_test_wiremock");
        assertThat(calls.get(0).getHeader("Idempotency-Key")).isEqualTo("pay-" + view.get("paymentId").asText());
        assertThat(calls.get(0).getHeader("Stripe-Version")).isNotBlank();
        // aucune donnée de carte ne passe par le backend, et le secret n'est pas stocké
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'payments'", String.class))
                .noneMatch(c -> c.contains("secret") || c.contains("card"));

        // la passerelle qui a ouvert le paiement est retenue : annulation et remboursement repartiront par elle
        assertThat(jdbc.queryForObject("SELECT provider FROM payments WHERE booking_id = ?", String.class,
                UUID.fromString(s.bookingId))).isEqualTo("STRIPE");

        JsonNode payment = payment(s.brand, s.bookingId);
        assertThat(payment.get("status").asText()).isEqualTo("PENDING");
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("800");
        assertThat(payment.get("splits")).isEmpty(); // les parts n'existent qu'une fois les fonds reçus
    }

    @Test
    void replayingTheSameKeyOrCallingAgainNeverCreatesASecondPaymentIntent() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);

        JsonNode first = pay(s, "same-key");
        JsonNode replay = pay(s, "same-key");
        JsonNode otherKey = pay(s, "another-key");

        assertThat(replay).isEqualTo(first);
        assertThat(otherKey.get("paymentId").asText()).isEqualTo(first.get("paymentId").asText());
        assertThat(otherKey.get("paymentIntentId").asText()).isEqualTo(first.get("paymentIntentId").asText());
        assertThat(otherKey.get("clientSecret").asText()).isNotBlank(); // relu depuis Stripe
        assertThat(stripeCalls("/v1/payment_intents")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE booking_id = ?", Integer.class, UUID.fromString(s.bookingId)))
                .isEqualTo(1);
    }

    @Test
    void concurrentPayRequestsCreateASinglePayment() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String key = "race-" + (i % 2); // deux clés différentes, deux requêtes chacune
                calls.add(() -> body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay")
                        .header("Idempotency-Key", key), s.brand.accessToken(), null)).get("paymentId").asText());
            }
            List<String> ids = new ArrayList<>();
            for (Future<String> f : pool.invokeAll(calls)) {
                ids.add(f.get());
            }
            assertThat(ids).containsOnly(ids.get(0));
        } finally {
            pool.shutdownNow();
        }
        assertThat(stripeCalls("/v1/payment_intents")).hasSize(1);
    }

    // ------------------------------------------------------------------ résilience (Stripe)

    @Test
    void aTransientStripeErrorIsRetriedWithTheSameIdempotencyKey() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1).inScenario("flaky")
                .whenScenarioStateIs(com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED).willSetStateTo("recovered")
                .willReturn(aResponse().withStatus(503).withBody("{\"error\":{\"message\":\"temporarily unavailable\"}}")));

        JsonNode view = pay(s, "pay-retry");

        assertThat(view.get("paymentIntentId").asText()).startsWith("pi_");
        var calls = stripeCalls("/v1/payment_intents");
        assertThat(calls).hasSize(2); // 1 échec + 1 succès
        assertThat(calls.get(0).getHeader("Idempotency-Key")).isEqualTo(calls.get(1).getHeader("Idempotency-Key"));
    }

    @Test
    void whenStripeStaysDownTheRequestFailsCleanlyAndNothingIsRecorded() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1).willReturn(aResponse().withStatus(500)));

        perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay").header("Idempotency-Key", "down"),
                s.brand.accessToken(), null)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_UNAVAILABLE"));

        assertThat(stripeCalls("/v1/payment_intents")).hasSize(3); // 1 + 2 nouvelles tentatives
        getJson("/api/v1/bookings/" + s.bookingId + "/payment", s.brand.accessToken()).andExpect(status().isNotFound());
        // la clé n'est pas « brûlée » : une fois Stripe rétabli, la même requête aboutit
        WIREMOCK.resetAll();
        com.yougc.support.StripeStubs.install(WIREMOCK);
        assertThat(pay(s, "down").get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void aRejectionFromStripeIsNotRetried() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/payment_intents")).atPriority(1).willReturn(aResponse().withStatus(400)
                .withBody("{\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Invalid currency\"}}")));

        perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/pay").header("Idempotency-Key", "bad"),
                s.brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PAYMENT_PROVIDER_REJECTED"))
                .andExpect(jsonPath("$.detail").value("Invalid currency"));

        assertThat(stripeCalls("/v1/payment_intents")).hasSize(1);
    }

    // ------------------------------------------------------------------ webhook payment_intent.succeeded

    @Test
    void theSucceededWebhookEscrowsTheFundsConfirmsTheBookingAndOpensTheChat() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());

        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000))
                .andExpect(status().isOk()).andExpect(jsonPath("$.received").value(true));

        JsonNode payment = payment(s.brand, s.bookingId);
        assertThat(payment.get("status").asText()).isEqualTo("ESCROWED");
        assertThat(payment.get("paidAt").asText()).isNotBlank();
        assertThat(payment.get("escrowBalance").decimalValue()).isEqualByComparingTo("800");
        assertThat(payment.get("splits")).hasSize(2);
        assertThat(payment.get("splits").findValuesAsText("status")).containsOnly("PENDING");
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode split : payment.get("splits")) {
            sum = sum.add(split.get("amount").decimalValue());
        }
        assertThat(sum).isEqualByComparingTo("800");
        // grand livre : BRAND → ESCROW, équilibré
        assertThat(ledgerRows(paymentId)).isEqualTo(2);
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("800");
        assertThat(ledgerBalance(paymentId, "BRAND")).isEqualByComparingTo("-800");
        // chaîne d'événements : PaymentEscrowed → BookingConfirmed → chat
        assertThat(events.of(PaymentEvents.PaymentEscrowedEvent.class)).hasSize(1);
        assertThat(events.of(BookingEvents.BookingConfirmedEvent.class)).hasSize(1);
        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(body(getJson("/api/v1/conversations", s.videographer.accessToken()))).hasSize(1);
        getJson("/api/v1/bookings/" + s.bookingId + "/history", s.brand.accessToken())
                .andExpect(jsonPath("$[1].toStatus").value("CONFIRMED"));
    }

    @Test
    void replayingTheSameWebhookEventTwiceHasNoSecondEffect() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());
        String payload = succeeded("evt_replayed_1", pi.get("paymentIntentId").asText(), 80_000);

        webhook(payload).andExpect(status().isOk());
        webhook(payload).andExpect(status().isOk());
        webhook(payload).andExpect(status().isOk());

        assertThat(ledgerRows(paymentId)).isEqualTo(2); // pas de double écriture
        assertThat(payment(s.brand, s.bookingId).get("splits")).hasSize(2);
        assertThat(events.of(PaymentEvents.PaymentEscrowedEvent.class)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stripe_events WHERE stripe_event_id = 'evt_replayed_1'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT processed_at IS NOT NULL FROM stripe_events WHERE stripe_event_id = 'evt_replayed_1'", Boolean.class)).isTrue();
    }

    @Test
    void theSameEventDeliveredConcurrentlyIsProcessedOnce() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());
        String payload = succeeded("evt_concurrent_1", pi.get("paymentIntentId").asText(), 80_000);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> webhook(payload).andReturn().getResponse().getStatus());
            }
            for (Future<Integer> f : pool.invokeAll(calls)) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(ledgerRows(paymentId)).isEqualTo(2);
        assertThat(payment(s.brand, s.bookingId).get("splits")).hasSize(2);
        assertThat(events.of(PaymentEvents.PaymentEscrowedEvent.class)).hasSize(1);
    }

    @Test
    void anotherEventForAnAlreadyEscrowedPaymentIsIgnored() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());

        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000)).andExpect(status().isOk());
        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000)).andExpect(status().isOk()); // autre id d'événement

        assertThat(ledgerRows(paymentId)).isEqualTo(2);
        assertThat(events.of(PaymentEvents.PaymentEscrowedEvent.class)).hasSize(1);
    }

    @Test
    void anAmountDifferentFromTheExpectedOneIsNeverEscrowed() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());
        String evt = newEventId();

        webhook(succeeded(evt, pi.get("paymentIntentId").asText(), 79_999)).andExpect(status().is5xxServerError());

        assertThat(paymentStatus(paymentId)).isEqualTo("PENDING");
        assertThat(ledgerRows(paymentId)).isZero();
        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("PENDING");
        // l'événement n'est pas marqué comme traité : Stripe pourra le renvoyer
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stripe_events WHERE stripe_event_id = ?", Integer.class, evt)).isZero();
    }

    @Test
    void eventsForUnknownObjectsOrTypesAreAcknowledgedWithoutEffect() throws Exception {
        webhook(succeeded(newEventId(), "pi_does_not_exist", 1000)).andExpect(status().isOk());
        webhook(eventJson(newEventId(), "customer.created", "{\"id\":\"cus_1\"}")).andExpect(status().isOk());
        webhook(eventJson(newEventId(), "account.updated", "{\"id\":\"acct_not_ours\",\"payouts_enabled\":true}")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ signature

    @Test
    void aWebhookWithoutAValidSignatureIsRejectedAndHasNoEffect() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());
        String payload = succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000);
        long now = clock.instant().getEpochSecond();

        webhook(payload, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        webhook(payload, "garbage").andExpect(status().isBadRequest());
        webhook(payload, StripeSignature.header(payload, "whsec_wrong_secret", now)).andExpect(status().isBadRequest());
        // corps modifié après signature
        webhook(payload.replace("80000", "10"), StripeSignature.header(payload, WEBHOOK_SECRET, now)).andExpect(status().isBadRequest());
        // horodatage hors tolérance (anti-rejeu)
        webhook(payload, StripeSignature.header(payload, WEBHOOK_SECRET, now - 600)).andExpect(status().isBadRequest());
        webhook(payload, StripeSignature.header(payload, WEBHOOK_SECRET, now + 600)).andExpect(status().isBadRequest());

        assertThat(paymentStatus(paymentId)).isEqualTo("PENDING");
        assertThat(ledgerRows(paymentId)).isZero();
        // et avec la bonne signature, ça passe
        webhook(payload).andExpect(status().isOk());
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
    }

    @Test
    void theSignatureToleranceFollowsTheInjectedClock() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        String payload = succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000);
        String header = StripeSignature.header(payload, WEBHOOK_SECRET, clock.instant().getEpochSecond());

        clock.advance(Duration.ofMinutes(6)); // la signature date de plus de 5 minutes

        webhook(payload, header).andExpect(status().isBadRequest());
    }

    @Test
    void malformedJsonWithAValidSignatureIsABadRequest() throws Exception {
        webhook("{not json").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAYLOAD"));
        webhook("{\"foo\":1}").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ annulation du PaymentIntent

    @Test
    void aCanceledPaymentIntentFailsThePaymentAndAllowsANewAttempt() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode first = pay(s, "first");

        webhook(eventJson(newEventId(), "payment_intent.canceled", "{\"id\":\"" + first.get("paymentIntentId").asText() + "\"}"))
                .andExpect(status().isOk());

        assertThat(paymentStatus(UUID.fromString(first.get("paymentId").asText()))).isEqualTo("FAILED");
        JsonNode second = pay(s, "second");
        assertThat(second.get("paymentId").asText()).isNotEqualTo(first.get("paymentId").asText());
        assertThat(second.get("paymentIntentId").asText()).isNotEqualTo(first.get("paymentIntentId").asText());
        assertThat(stripeCalls("/v1/payment_intents")).hasSize(2);
    }

    // ------------------------------------------------------------------ visibilité

    @Test
    void creatorsOnlySeeTheirOwnShareAndNeverTheTotals() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);

        JsonNode asCreator = payment(s.videographer, s.bookingId);

        assertThat(asCreator.has("amount")).isFalse();
        assertThat(asCreator.has("platformFee")).isFalse();
        assertThat(asCreator.has("escrowBalance")).isFalse();
        assertThat(asCreator.get("refunds")).isEmpty();
        assertThat(asCreator.get("splits")).hasSize(1);
        assertThat(asCreator.get("splits").get(0).get("creatorId").asText()).isEqualTo(s.videographerId.toString());
        assertThat(asCreator.get("splits").get(0).get("amount").decimalValue()).isEqualByComparingTo("500");
        // un étranger, une autre marque : 404 ; l'admin voit tout
        Account other = registerBrand("Other");
        Account outsider = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 3.0));
        getJson("/api/v1/bookings/" + s.bookingId + "/payment", other.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId + "/payment", outsider.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId + "/payment", null).andExpect(status().isUnauthorized());
        assertThat(payment(adminAccount(), s.bookingId).get("splits")).hasSize(2);
    }
}
