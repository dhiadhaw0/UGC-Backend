package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.event.PaymentEvents;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Libération par créateur, remboursements, annulations. Dans chaque scénario le grand livre doit rester équilibré
 * (somme DEBIT − CREDIT = 0) : c'est l'invariant central du module.
 */
class EscrowServiceIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    @Autowired
    PlatformSettingsService settings;

    private UUID bookingUuid(Scenario s) {
        return UUID.fromString(s.bookingId);
    }

    private Account cachedAdmin;

    /** Un seul compte admin par test : les clés d'idempotence sont propres à chaque utilisateur. */
    private Account admin() throws Exception {
        if (cachedAdmin == null) {
            cachedAdmin = adminAccount();
        }
        return cachedAdmin;
    }

    private JsonNode refund(Account who, Scenario s, Object amount, String key) throws Exception {
        Map<String, Object> body = amount == null ? Map.of("reason", "Litige") : Map.of("amount", amount, "reason", "Litige");
        return body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/refund").header("Idempotency-Key", key),
                who.accessToken(), body).andExpect(status().isOk()));
    }

    // ------------------------------------------------------------------ libération

    @Test
    void releasingOneCreatorTransfersHisShareMinusTheCommission() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        EscrowService.ReleaseResult result = escrow.release(bookingUuid(s), s.videographerId); // 500 € : 15 % = 75 €

        assertThat(result.released()).isTrue();
        assertThat(result.platformFee()).isEqualByComparingTo("75.00");
        assertThat(result.netAmount()).isEqualByComparingTo("425.00");
        assertThat(result.allReleased()).isFalse();
        // transfert Stripe vers le compte connecté, avec une clé d'idempotence liée à la part
        var transfers = stripeCalls("/v1/transfers");
        assertThat(transfers).hasSize(1);
        Map<String, String> form = form(transfers.get(0));
        assertThat(form).containsEntry("amount", "42500").containsEntry("currency", "eur")
                .containsEntry("destination", testData.stripeAccountOf(s.videographerId))
                .containsEntry("transfer_group", "booking_" + s.bookingId);
        assertThat(transfers.get(0).getHeader("Idempotency-Key")).isEqualTo("release-" + result.splitId());

        JsonNode payment = payment(s.brand, s.bookingId);
        assertThat(payment.get("status").asText()).isEqualTo("PARTIALLY_RELEASED");
        assertThat(payment.get("escrowBalance").decimalValue()).isEqualByComparingTo("300");
        // grand livre : ESCROW 800 → CREATOR 425 + PLATFORM 75, il reste 300 en séquestre
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("300");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("75");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        // la part du créateur est marquée libérée, l'autre est intacte
        for (JsonNode split : payment.get("splits")) {
            boolean released = split.get("creatorId").asText().equals(s.videographerId.toString());
            assertThat(split.get("status").asText()).isEqualTo(released ? "RELEASED" : "PENDING");
            if (released) {
                assertThat(split.get("platformFee").decimalValue()).isEqualByComparingTo("75");
                assertThat(split.get("releasedAt").asText()).isNotBlank();
            }
        }
    }

    @Test
    void releasingEveryCreatorCompletesThePayment() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        escrow.release(bookingUuid(s), s.videographerId);
        EscrowService.ReleaseResult last = escrow.release(bookingUuid(s), s.audioId); // 300 € : 15 % = 45 €

        assertThat(last.allReleased()).isTrue();
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680"); // 425 + 255
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("120"); // 15 % de 800
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(events.of(PaymentEvents.EscrowReleasedEvent.class)).hasSize(2);
        assertThat(events.of(PaymentEvents.EscrowReleasedEvent.class).get(1).allReleased()).isTrue();
        assertThat(stripeCalls("/v1/transfers")).hasSize(2);
        // le total versé + la commission = ce que la marque a payé
        assertThat(ledgerBalance(paymentId, "CREATOR").add(ledgerBalance(paymentId, "PLATFORM")))
                .isEqualByComparingTo(ledgerBalance(paymentId, "BRAND").negate());
    }

    @Test
    void theCommissionComesFromPlatformSettingsAndIsFrozenWhenThePaymentIsCreated() throws Exception {
        settings.update(PlatformSettingsService.Keys.PLATFORM_FEE_PERCENT, "10", null);
        try {
            Scenario s = scenario();
            payAndEscrow(s);
            // changer le réglage après le paiement ne touche pas ce paiement : le taux a été figé à sa création (E4)
            settings.update(PlatformSettingsService.Keys.PLATFORM_FEE_PERCENT, "20", null);

            EscrowService.ReleaseResult result = escrow.release(bookingUuid(s), s.videographerId);

            assertThat(result.platformFee()).isEqualByComparingTo("50.00");
            assertThat(result.netAmount()).isEqualByComparingTo("450.00");
        } finally {
            settings.update(PlatformSettingsService.Keys.PLATFORM_FEE_PERCENT, "15", null);
        }
    }

    @Test
    void releasingTwiceTransfersOnlyOnce() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);

        EscrowService.ReleaseResult first = escrow.release(bookingUuid(s), s.videographerId);
        EscrowService.ReleaseResult second = escrow.release(bookingUuid(s), s.videographerId);

        assertThat(first.released()).isTrue();
        assertThat(second.released()).isFalse(); // rejeu : aucun effet
        assertThat(second.transferId()).isEqualTo(first.transferId());
        assertThat(stripeCalls("/v1/transfers")).hasSize(1);
        assertThat(ledgerRows(paymentIdOf(s.bookingId))).isEqualTo(2 + 4); // paiement (2) + transfert (2) + commission (2)
    }

    @Test
    void twoSimultaneousReleasesOfTheSameShareOnlyOnePasses() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                calls.add(() -> escrow.release(bookingUuid(s), s.videographerId).released());
            }
            int releasedCount = 0;
            for (Future<Boolean> f : pool.invokeAll(calls)) {
                releasedCount += f.get() ? 1 : 0;
            }
            assertThat(releasedCount).isEqualTo(1); // une seule libération effective
        } finally {
            pool.shutdownNow();
        }

        assertThat(stripeCalls("/v1/transfers")).hasSize(1);
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425"); // jamais 850
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("300");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void simultaneousReleasesOfDifferentSharesAreBothApplied() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Boolean>> calls = List.of(
                    () -> escrow.release(bookingUuid(s), s.videographerId).released(),
                    () -> escrow.release(bookingUuid(s), s.audioId).released());
            for (Future<Boolean> f : pool.invokeAll(calls)) {
                assertThat(f.get()).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(stripeCalls("/v1/transfers")).hasSize(2);
    }

    @Test
    void aCreatorWhoCannotBePaidKeepsHisShareInEscrow() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        testData.setPayouts(s.videographerId, false);

        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerId))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PAYOUT_ACCOUNT_NOT_READY"));

        assertThat(stripeCalls("/v1/transfers")).isEmpty();
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("800");
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        // une fois l'onboarding terminé, la libération passe
        testData.setPayouts(s.videographerId, true);
        assertThat(escrow.release(bookingUuid(s), s.videographerId).released()).isTrue();
    }

    @Test
    void aFailedStripeTransferChangesNothingAndCanBeRetried() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/transfers")).atPriority(1).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerId))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PAYMENT_PROVIDER_UNAVAILABLE"));

        assertThat(stripeCalls("/v1/transfers")).hasSize(3);
        assertThat(ledgerRows(paymentId)).isEqualTo(2); // seulement l'écriture du paiement
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(payment(s.brand, s.bookingId).get("splits").findValuesAsText("status")).containsOnly("PENDING");

        WIREMOCK.resetAll();
        com.yougc.support.StripeStubs.install(WIREMOCK);
        assertThat(escrow.release(bookingUuid(s), s.videographerId).released()).isTrue();
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void releaseNeedsAnEscrowedPaymentAndAKnownShare() throws Exception {
        Scenario s = scenario();
        // pas encore de paiement
        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerId))
                .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.getCode()).isEqualTo("NO_PAYMENT"));
        everyoneAccepts(s);
        pay(s, "p"); // PaymentIntent créé mais pas encore payé
        // les parts n'existent qu'une fois l'argent reçu
        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerId))
                .isInstanceOf(com.yougc.exception.ResourceNotFoundException.class);
    }

    @Test
    void releasingForSomeoneWhoIsNotInTheBookingIsRefused() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);

        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerSpareId))
                .isInstanceOf(com.yougc.exception.ResourceNotFoundException.class);
        assertThat(stripeCalls("/v1/transfers")).isEmpty();
    }

    // ------------------------------------------------------------------ remboursement (admin)

    @Test
    void anAdminRefundsTheWholeEscrow() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        JsonNode refund = refund(admin(), s, null, "refund-1");

        assertThat(refund.get("amount").decimalValue()).isEqualByComparingTo("800");
        assertThat(refund.get("status").asText()).isEqualTo("SUCCEEDED");
        var calls = stripeCalls("/v1/refunds");
        assertThat(calls).hasSize(1);
        assertThat(form(calls.get(0))).containsEntry("amount", "80000");
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "BRAND")).isEqualByComparingTo("0"); // la marque est remboursée
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        JsonNode payment = payment(s.brand, s.bookingId);
        assertThat(payment.get("splits").findValuesAsText("status")).containsOnly("REFUNDED");
        assertThat(payment.get("refunds")).hasSize(1);
        assertThat(payment.get("escrowBalance").decimalValue()).isEqualByComparingTo("0");
        assertThat(events.of(PaymentEvents.PaymentRefundedEvent.class)).hasSize(1);
        // plus rien à libérer
        assertThatThrownBy(() -> escrow.release(bookingUuid(s), s.videographerId))
                .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.getCode()).isEqualTo("SPLIT_REFUNDED"));
    }

    @Test
    void aPartialRefundShrinksTheSharesProportionallyAndKeepsThePaymentOpen() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        refund(admin(), s, "100.00", "partial-1");

        assertThat(stripeCalls("/v1/refunds")).hasSize(1);
        assertThat(form(stripeCalls("/v1/refunds").get(0))).containsEntry("amount", "10000");
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("700");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        JsonNode payment = payment(s.brand, s.bookingId);
        assertThat(payment.get("escrowBalance").decimalValue()).isEqualByComparingTo("700");
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode split : payment.get("splits")) {
            sum = sum.add(split.get("amount").decimalValue());
            assertThat(split.get("status").asText()).isEqualTo("PENDING");
        }
        assertThat(sum).isEqualByComparingTo("700");
        // 500 − 62,50 = 437,50 ; 300 − 37,50 = 262,50
        for (JsonNode split : payment.get("splits")) {
            BigDecimal expected = split.get("creatorId").asText().equals(s.videographerId.toString()) ? new BigDecimal("437.50") : new BigDecimal("262.50");
            assertThat(split.get("amount").decimalValue()).isEqualByComparingTo(expected);
        }
        // la commission porte sur la part réduite : 15 % de 437,50 = 65,625 → 65,63
        EscrowService.ReleaseResult released = escrow.release(bookingUuid(s), s.videographerId);
        assertThat(released.platformFee()).isEqualByComparingTo("65.63");
        assertThat(released.netAmount()).isEqualByComparingTo("371.87");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void refundsCannotExceedWhatIsStillInEscrowAndReleasedMoneyIsNeverRefundable() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        escrow.release(bookingUuid(s), s.videographerId); // 500 € partent chez le créateur : il reste 300 €
        String path = "/api/v1/bookings/" + s.bookingId + "/refund";

        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "too-much"), admin().accessToken(), Map.of("amount", "300.01"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_BALANCE"));
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "zero"), admin().accessToken(), Map.of("amount", "0"))
                .andExpect(status().isBadRequest());
        assertThat(stripeCalls("/v1/refunds")).isEmpty();

        JsonNode ok = refund(admin(), s, null, "rest"); // sans montant = tout ce qui reste
        assertThat(ok.get("amount").decimalValue()).isEqualByComparingTo("300");
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425"); // déjà versé : conservé
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        // plus rien à rembourser
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "again"), admin().accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void refundRulesIdempotencyAndAccess() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        String path = "/api/v1/bookings/" + s.bookingId + "/refund";

        // clé obligatoire, réservé à l'admin
        perform(MockMvcRequestBuilders.post(path), admin().accessToken(), Map.of("amount", "10"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), s.brand.accessToken(), Map.of("amount", "10"))
                .andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), s.videographer.accessToken(), null)
                .andExpect(status().isForbidden());
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "k"), null, null).andExpect(status().isUnauthorized());
        assertThat(stripeCalls("/v1/refunds")).isEmpty();

        // rejeu avec la même clé : même remboursement, un seul appel à Stripe, un seul mouvement
        JsonNode first = refund(admin(), s, "50.00", "dup-key");
        JsonNode replay = refund(admin(), s, "50.00", "dup-key");
        assertThat(replay).isEqualTo(first);
        assertThat(stripeCalls("/v1/refunds")).hasSize(1);
        assertThat(ledgerBalance(paymentIdOf(s.bookingId), "ESCROW")).isEqualByComparingTo("750");
        // même clé mais montant différent : refusé
        perform(MockMvcRequestBuilders.post(path).header("Idempotency-Key", "dup-key"), admin().accessToken(), Map.of("amount", "60.00"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void aBookingWithoutEscrowedFundsCannotBeRefunded() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        pay(s, "p"); // PENDING : pas d'argent reçu

        perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/refund").header("Idempotency-Key", "x"),
                admin().accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_REFUNDABLE"));
        assertThat(stripeCalls("/v1/refunds")).isEmpty();
    }

    // ------------------------------------------------------------------ annulation du booking

    @Test
    void cancellingAfterPaymentWasStartedButNotReceivedCancelsThePaymentIntent() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk());

        assertThat(stripeCalls("/v1/payment_intents/" + pi.get("paymentIntentId").asText() + "/cancel")).hasSize(1);
        assertThat(paymentStatus(UUID.fromString(pi.get("paymentId").asText()))).isEqualTo("FAILED");
        assertThat(stripeCalls("/v1/refunds")).isEmpty();
    }

    @Test
    void cancellingAfterEscrowRefundsTheBrandInFull() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), Map.of("reason", "Annulé")).andExpect(status().isOk());

        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(form(stripeCalls("/v1/refunds").get(0))).containsEntry("amount", "80000");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "BRAND")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(payment(s.brand, s.bookingId).get("splits").findValuesAsText("status")).containsOnly("REFUNDED");
    }

    @Test
    void theCancellationProcessingFeeComesFromPlatformSettings() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        settings.update(PlatformSettingsService.Keys.CANCELLATION_FEE_PERCENT, "10", null);
        try {
            postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk());
        } finally {
            settings.update(PlatformSettingsService.Keys.CANCELLATION_FEE_PERCENT, "0", null);
        }

        assertThat(form(stripeCalls("/v1/refunds").get(0))).containsEntry("amount", "72000"); // 800 − 10 %
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("80"); // frais de traitement conservés
        assertThat(ledgerBalance(paymentId, "BRAND")).isEqualByComparingTo("-80"); // la marque a perdu 80 € nets
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void ifTheRefundFailsTheCancellationIsRolledBackAndNoMoneyMoves() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/refunds")).atPriority(1).willReturn(aResponse().withStatus(500)));

        postJson("/api/v1/bookings/" + s.bookingId + "/cancel", s.brand.accessToken(), null).andExpect(status().isBadGateway());

        assertThat(booking(s.brand, s.bookingId).get("status").asText()).isEqualTo("CONFIRMED"); // pas annulé sans remboursement
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(ledgerRows(paymentId)).isEqualTo(2);
    }

    @Test
    void aPaymentThatArrivesAfterTheBookingWasCancelledIsRefundedImmediately() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        JsonNode pi = pay(s, "p");
        // l'annulation côté Stripe échoue silencieusement (le client a payé en même temps) : on simule en annulant
        // le booking sans passer par le PaymentIntent
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));

        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), 80_000)).andExpect(status().isOk());

        UUID paymentId = UUID.fromString(pi.get("paymentId").asText());
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(stripeCalls("/v1/refunds")).hasSize(1);
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(events.of(com.yougc.event.BookingEvents.BookingConfirmedEvent.class)).isEmpty(); // pas de confirmation
    }

    // ------------------------------------------------------------------ grand livre

    @Test
    void theLedgerIsAppendOnlyEvenForSql() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        assertThatThrownBy(() -> jdbc.update("UPDATE ledger_entries SET amount = 1 WHERE payment_id = ?", paymentId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM ledger_entries WHERE payment_id = ?", paymentId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE ledger_entries"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");

        assertThat(ledgerRows(paymentId)).isEqualTo(2);
    }

    @Test
    void theLedgerStaysBalancedAfterAFullLifecycle() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);

        refund(admin(), s, "40.00", "r1");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        escrow.release(bookingUuid(s), s.videographerId);
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        refund(admin(), s, "10.00", "r2");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        escrow.release(bookingUuid(s), s.audioId);
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");

        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        // la marque a payé 800 et récupéré 50 : net 750 = ce qui a été versé aux créateurs + la commission
        assertThat(ledgerBalance(paymentId, "BRAND").negate()).isEqualByComparingTo("750");
        assertThat(ledgerBalance(paymentId, "CREATOR").add(ledgerBalance(paymentId, "PLATFORM"))).isEqualByComparingTo("750");
    }
}
