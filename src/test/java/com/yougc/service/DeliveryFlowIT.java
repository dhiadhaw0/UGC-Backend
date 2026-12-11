package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Parcours complet : brief → équipe → booking → paiement → livraison → révision → approbation → libération → avis. */
class DeliveryFlowIT extends AbstractDeliveryTest {

    @Test
    void fullJourneyFromBriefToCompletedBookingWithReleaseAndReviews() throws Exception {
        Scenario s = escrowedScenario();
        UUID bookingUuid = UUID.fromString(s.bookingId);
        UUID paymentId = paymentIdOf(s.bookingId);
        assertThat(bookingStatus(s.bookingId)).isEqualTo("CONFIRMED");

        // une livraison PENDING par créateur ; chacun ne voit que la sienne
        assertThat(deliveries(s.brand, s.bookingId)).hasSize(2);
        JsonNode mine = deliveries(s.videographer, s.bookingId);
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("status").asText()).isEqualTo("PENDING");
        assertThat(mine.get(0).get("maxRevisions").asInt()).isEqualTo(2);
        String videoDelivery = deliveryIdOf(s, s.videographerId);
        String audioDelivery = deliveryIdOf(s, s.audioId);

        // la vidéaste livre un FINAL et un RAW : le booking démarre, la marque est prévenue, le RAW lui reste caché
        String finalKey = upload(s.videographer, s.bookingId, "image/png", 4096);
        String rawKey = upload(s.videographer, s.bookingId, "image/png", 8192);
        JsonNode submitted = body(submit(s.videographer, s.bookingId, List.of(file(finalKey, "FINAL"), file(rawKey, "RAW")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("UNDER_REVIEW")));
        assertThat(submitted.get("files")).hasSize(2); // le créateur voit tout
        assertThat(bookingStatus(s.bookingId)).isEqualTo("IN_PROGRESS");
        JsonNode brandView = deliveries(s.brand, s.bookingId);
        for (JsonNode d : brandView) {
            if (d.get("id").asText().equals(videoDelivery)) {
                assertThat(d.get("files")).hasSize(1);
                assertThat(d.get("files").get(0).get("fileType").asText()).isEqualTo("FINAL");
            }
        }
        assertThat(countOf(notificationTypes(s.brand), "DELIVERABLE_TO_REVIEW")).isEqualTo(1);

        // l'audio livre : tout est soumis, le booking passe DELIVERED
        uploadAndSubmit(s.audio, s.bookingId);
        assertThat(bookingStatus(s.bookingId)).isEqualTo("DELIVERED");

        // révision demandée sur l'audio : le créateur est prévenu, il corrige et relivre
        requestRevision(s.brand, audioDelivery, "Le son est trop faible").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVISION_REQUESTED"))
                .andExpect(jsonPath("$.revisionCount").value(1))
                .andExpect(jsonPath("$.reviewComment").value("Le son est trop faible"));
        assertThat(countOf(notificationTypes(s.audio), "REVISION_REQUESTED")).isEqualTo(1);
        uploadAndSubmit(s.audio, s.bookingId);
        assertThat(deliveryStatus(audioDelivery)).isEqualTo("UNDER_REVIEW");

        // approbation de la vidéo : la part de la vidéaste est libérée (500 € - 15 %), le RAW devient visible
        approve(s.brand, videoDelivery).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(bookingStatus(s.bookingId)).isEqualTo("DELIVERED"); // l'audio n'est pas encore approuvé
        assertThat(paymentStatus(paymentId)).isEqualTo("PARTIALLY_RELEASED");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("425");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("75");

        // gains : la vidéaste a reçu 500 € - 75 € ; l'audio est encore en séquestre (300 €, commission non fixée)
        JsonNode videoEarnings = body(getJson("/api/v1/creators/me/earnings", s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(videoEarnings.get("totals")).hasSize(1);
        JsonNode videoTotal = videoEarnings.get("totals").get(0);
        assertThat(videoTotal.get("currency").asText()).isEqualTo("EUR");
        assertThat(videoTotal.get("released").decimalValue()).isEqualByComparingTo("425");
        assertThat(videoTotal.get("platformFees").decimalValue()).isEqualByComparingTo("75");
        assertThat(videoTotal.get("inEscrow").decimalValue()).isEqualByComparingTo("0");
        JsonNode videoItem = videoEarnings.get("items").get("content").get(0);
        assertThat(videoItem.get("source").asText()).isEqualTo("BOOKING");
        assertThat(videoItem.get("status").asText()).isEqualTo("RELEASED");
        assertThat(videoItem.get("netAmount").decimalValue()).isEqualByComparingTo("425");
        JsonNode audioTotal = body(getJson("/api/v1/creators/me/earnings", s.audio.accessToken()).andExpect(status().isOk()))
                .get("totals").get(0);
        assertThat(audioTotal.get("inEscrow").decimalValue()).isEqualByComparingTo("300");
        assertThat(audioTotal.get("released").decimalValue()).isEqualByComparingTo("0");
        // une marque n'a pas de gains
        getJson("/api/v1/creators/me/earnings", s.brand.accessToken()).andExpect(status().isForbidden());
        for (JsonNode d : deliveries(s.brand, s.bookingId)) {
            if (d.get("id").asText().equals(videoDelivery)) {
                assertThat(d.get("files")).hasSize(2);
            }
        }
        List<String> videographerNotifications = notificationTypes(s.videographer);
        assertThat(countOf(videographerNotifications, "DELIVERABLE_APPROVED")).isEqualTo(1);
        assertThat(countOf(videographerNotifications, "PAYMENT_RELEASED")).isEqualTo(1);

        // approbation de l'audio : tout est libéré, le booking est COMPLETED
        approve(s.brand, audioDelivery).andExpect(status().isOk());
        assertThat(bookingStatus(s.bookingId)).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("120");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        JsonNode audioFinal = body(getJson("/api/v1/creators/me/earnings", s.audio.accessToken()).andExpect(status().isOk()))
                .get("totals").get(0);
        assertThat(audioFinal.get("released").decimalValue()).isEqualByComparingTo("255");
        assertThat(audioFinal.get("platformFees").decimalValue()).isEqualByComparingTo("45");
        assertThat(audioFinal.get("inEscrow").decimalValue()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_status_history WHERE booking_id = ? AND to_status = 'COMPLETED'",
                Integer.class, bookingUuid)).isEqualTo(1);

        // un approbation rejouée est refusée sans effet financier
        approve(s.brand, videoDelivery).andExpect(status().isConflict());
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680");

        // avis croisés : la marque note la vidéaste, la vidéaste note la marque
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("creatorId", s.videographerId.toString(), "rating", 5, "comment", "Excellent")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(5));
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("creatorId", s.videographerId.toString(), "rating", 1)).andExpect(status().isConflict());
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("creatorId", s.audioId.toString(), "rating", 4)).andExpect(status().isCreated());
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.videographer.accessToken(),
                Map.of("rating", 4, "comment", "Brief clair")).andExpect(status().isCreated());
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("rating", 5)).andExpect(status().isBadRequest()); // creatorId obligatoire côté marque
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("creatorId", s.audioSpareId.toString(), "rating", 5)).andExpect(status().isNotFound()); // pas dans l'équipe

        // lecture : chacun voit les avis qu'il a écrits ou reçus, jamais ceux des autres sur un tiers
        getJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3)); // 2 écrits + 1 reçu
        getJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.videographer.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)) // 1 reçu de la marque + 1 écrit
                .andExpect(jsonPath("$[?(@.rating==4 && @.comment=='Brief clair')]").exists());
        getJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.audio.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)); // seulement celui reçu de la marque
        getJson("/api/v1/bookings/" + s.bookingId + "/reviews", adminAccount().accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
        getJson("/api/v1/bookings/" + s.bookingId + "/reviews", registerBrand("Stranger").accessToken())
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT rating_avg FROM creators WHERE id = ?", java.math.BigDecimal.class, s.videographerId))
                .isEqualByComparingTo("5.00");
        assertThat(jdbc.queryForObject("SELECT rating_count FROM creators WHERE id = ?", Integer.class, s.videographerId)).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.videographer), "REVIEW_RECEIVED")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.brand), "REVIEW_RECEIVED")).isEqualTo(1);
    }

    @Test
    void aCreatorWhoseBookingIsNotPaidYetHasNoEarnings() throws Exception {
        Scenario s = scenario(); // réservation créée et acceptée, rien n'est encore payé
        JsonNode earnings = body(getJson("/api/v1/creators/me/earnings", s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(earnings.get("totals")).isEmpty();
        assertThat(earnings.get("items").get("content")).isEmpty();
        assertThat(earnings.get("items").get("totalElements").asInt()).isZero();
    }

    @Test
    void reviewsAreOnlyOpenOnceTheBookingIsCompleted() throws Exception {
        Scenario s = escrowedScenario();
        postJson("/api/v1/bookings/" + s.bookingId + "/reviews", s.brand.accessToken(),
                Map.of("creatorId", s.videographerId.toString(), "rating", 5)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_COMPLETED"));
    }

    @Test
    void creatorsCanOnlyDeliverOnTheirOwnBookingWithTheirOwnFiles() throws Exception {
        Scenario s = escrowedScenario();
        String key = upload(s.videographer, s.bookingId, "image/png", 1024);

        // la marque ne livre pas ; un autre créateur non plus
        submit(s.brand, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isForbidden());
        Account stranger = accountOfCreator(testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 400, 4.0));
        submit(stranger, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isNotFound());
        // l'audio ne peut pas livrer le fichier de la vidéaste
        submit(s.audio, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FOREIGN_STORAGE_KEY"));
        // fichier jamais envoyé
        submit(s.videographer, s.bookingId, List.of(file("bookings/" + s.bookingId + "/" + s.videographerId + "/ghost.png", "FINAL")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));
        // RAW seul : rien à relire
        submit(s.videographer, s.bookingId, List.of(file(key, "RAW"))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_REVIEW"));
        // liste vide : validation
        submit(s.videographer, s.bookingId, List.of()).andExpect(status().isBadRequest());

        // soumission valide, puis la même clé ne peut pas être resoumise
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isConflict());

        // types et tailles refusés dès la pré-signature
        postJson("/api/v1/bookings/" + s.bookingId + "/uploads/presign", s.videographer.accessToken(),
                Map.of("contentType", "application/x-msdownload", "sizeBytes", 100)).andExpect(status().is4xxClientError());
        postJson("/api/v1/bookings/" + s.bookingId + "/uploads/presign", s.brand.accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isForbidden());
    }

    @Test
    void onlyTheBookingsBrandCanReviewDeliveries() throws Exception {
        Scenario s = escrowedScenario();
        uploadAndSubmit(s.videographer, s.bookingId);
        String deliveryId = deliveryIdOf(s, s.videographerId);

        approve(s.videographer, deliveryId).andExpect(status().isForbidden()); // le créateur n'approuve pas son propre travail
        Account otherBrand = registerBrand("Other");
        approve(otherBrand, deliveryId).andExpect(status().isNotFound()); // une autre marque ne voit même pas la ressource
        requestRevision(otherBrand, deliveryId, "non").andExpect(status().isNotFound());
        getJson("/api/v1/bookings/" + s.bookingId + "/deliveries", otherBrand.accessToken()).andExpect(status().isNotFound());
        requestRevision(s.brand, deliveryId, " ").andExpect(status().isBadRequest());

        assertThat(deliveryStatus(deliveryId)).isEqualTo("UNDER_REVIEW");
        assertThat(ledgerBalance(paymentIdOf(s.bookingId), "CREATOR")).isEqualByComparingTo("0");
    }

    @Test
    void aDeliveryCannotBeApprovedBeforeItIsSubmitted() throws Exception {
        Scenario s = escrowedScenario();
        approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isConflict());
        requestRevision(s.brand, deliveryIdOf(s, s.videographerId), "trop tôt").andExpect(status().isConflict());
    }
}
