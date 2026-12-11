package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Litiges : gel des fonds, décision de l'administration (marque / créateur / partage), traçabilité. */
class DisputeIT extends AbstractDeliveryTest {

    /** Séquestre de 800 € ; la vidéaste a livré (IN_PROGRESS), rien n'est encore libéré. */
    private Scenario inProgress() throws Exception {
        Scenario s = escrowedScenario();
        uploadAndSubmit(s.videographer, s.bookingId);
        assertThat(bookingStatus(s.bookingId)).isEqualTo("IN_PROGRESS");
        return s;
    }

    @Test
    void openingADisputeFreezesTheBookingAndTheEscrow() throws Exception {
        Scenario s = inProgress();
        String disputeId = openDispute(s.brand, s.bookingId);

        assertThat(bookingStatus(s.bookingId)).isEqualTo("DISPUTED");
        assertThat(countOf(notificationTypes(s.videographer), "DISPUTE_OPENED")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.brand), "DISPUTE_OPENED")).isZero(); // l'auteur n'est pas notifié de son propre litige

        // les fonds sont gelés : plus de livraison, d'approbation ni de second litige
        approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isConflict());
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", s.videographer.accessToken(), Map.of("reason", "bis"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DISPUTE_ALREADY_OPEN"));
        assertThat(ledgerBalance(paymentIdOf(s.bookingId), "ESCROW")).isEqualByComparingTo("800");

        // les participants relisent le litige et son état ; un étranger n'y a pas accès
        for (Account participant : new Account[]{s.brand, s.videographer, s.audio}) {
            getJson("/api/v1/bookings/" + s.bookingId + "/disputes", participant.accessToken()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(disputeId))
                    .andExpect(jsonPath("$[0].status").value("OPEN"));
        }
        getJson("/api/v1/bookings/" + s.bookingId + "/disputes", registerBrand("Stranger").accessToken())
                .andExpect(status().isNotFound());

        // le litige est visible côté admin, avec prise en charge
        Account admin = adminAccount();
        getJson("/api/v1/admin/disputes?status=OPEN", admin.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + disputeId + "')]").exists());
        postJson("/api/v1/admin/disputes/" + disputeId + "/review", admin.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
    }

    @Test
    void onlyParticipantsOpenDisputesOnlyOnActiveBookings() throws Exception {
        Scenario s = escrowedScenario();
        // CONFIRMED : pas de litige possible
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", s.brand.accessToken(), Map.of("reason", "trop tôt"))
                .andExpect(status().isConflict());
        uploadAndSubmit(s.videographer, s.bookingId);
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", registerBrand("Other").accessToken(), Map.of("reason", "x"))
                .andExpect(status().isNotFound());
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", adminAccount().accessToken(), Map.of("reason", "x"))
                .andExpect(status().isForbidden());
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", s.brand.accessToken(), Map.of("reason", " "))
                .andExpect(status().isBadRequest());
        // un créateur de l'équipe peut l'ouvrir
        postJson("/api/v1/bookings/" + s.bookingId + "/disputes", s.audio.accessToken(), Map.of("reason", "Brief changé en cours de route"))
                .andExpect(status().isCreated());
    }

    @Test
    void decidingForTheBrandRefundsTheWholeEscrowAndCancelsTheBooking() throws Exception {
        Scenario s = inProgress();
        UUID paymentId = paymentIdOf(s.bookingId);
        String disputeId = openDispute(s.brand, s.bookingId);

        JsonNode resolved = adminResolve(adminAccount(), disputeId, "BRAND", null);
        assertThat(resolved.get("status").asText()).isEqualTo("RESOLVED_BRAND");
        assertThat(bookingStatus(s.bookingId)).isEqualTo("CANCELLED");
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", BigDecimal.class, paymentId))
                .isEqualByComparingTo("800");
        assertThat(countOf(notificationTypes(s.brand), "DISPUTE_RESOLVED")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.brand), "PAYMENT_REFUNDED")).isEqualTo(1);

        // décision déjà prise : on ne tranche pas deux fois
        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", adminAccount().accessToken(),
                Map.of("decision", "CREATOR", "resolution", "Revirement")).andExpect(status().isConflict());
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("0");
    }

    @Test
    void decidingForTheCreatorsReleasesEverythingAndCompletesTheBooking() throws Exception {
        Scenario s = inProgress();
        UUID paymentId = paymentIdOf(s.bookingId);
        String disputeId = openDispute(s.brand, s.bookingId);

        assertThat(adminResolve(adminAccount(), disputeId, "CREATOR", null).get("status").asText()).isEqualTo("RESOLVED_CREATOR");
        assertThat(bookingStatus(s.bookingId)).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("120");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(countOf(notificationTypes(s.videographer), "PAYMENT_RELEASED")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.audio), "DISPUTE_RESOLVED")).isEqualTo(1);
    }

    @Test
    void aSplitDecisionRefundsTheBrandItsShareAndReleasesTheRest() throws Exception {
        Scenario s = inProgress();
        UUID paymentId = paymentIdOf(s.bookingId);
        String disputeId = openDispute(s.videographer, s.bookingId);

        assertThat(adminResolve(adminAccount(), disputeId, "SPLIT", 25).get("status").asText()).isEqualTo("SPLIT");
        assertThat(bookingStatus(s.bookingId)).isEqualTo("COMPLETED");
        // 25 % de 800 € remboursés (200 €) ; les 600 € restants sont libérés, commission de 15 % comprise
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", BigDecimal.class, paymentId))
                .isEqualByComparingTo("200");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR").add(ledgerBalance(paymentId, "PLATFORM"))).isEqualByComparingTo("600");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("90");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void splitNeedsAShareAndOnlyAdminsDecide() throws Exception {
        Scenario s = inProgress();
        String disputeId = openDispute(s.brand, s.bookingId);
        Account admin = adminAccount();

        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", admin.accessToken(),
                Map.of("decision", "SPLIT", "resolution", "partage")).andExpect(status().isBadRequest());
        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", admin.accessToken(),
                Map.of("decision", "SPLIT", "resolution", "partage", "brandSharePercent", 100)).andExpect(status().isBadRequest());
        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", s.brand.accessToken(),
                Map.of("decision", "BRAND", "resolution", "je me donne raison")).andExpect(status().isForbidden());
        postJson("/api/v1/admin/disputes/" + UUID.randomUUID() + "/resolve", admin.accessToken(),
                Map.of("decision", "BRAND", "resolution", "x")).andExpect(status().isNotFound());
        assertThat(bookingStatus(s.bookingId)).isEqualTo("DISPUTED");
        assertThat(ledgerBalance(paymentIdOf(s.bookingId), "ESCROW")).isEqualByComparingTo("800");
    }

    @Test
    void everyAdminDecisionIsWrittenToTheAuditLog() throws Exception {
        Scenario s = inProgress();
        String disputeId = openDispute(s.brand, s.bookingId);
        Account admin = adminAccount();
        adminResolve(admin, disputeId, "SPLIT", 50);

        JsonNode logs = body(getJson("/api/v1/admin/audit-logs?entityType=Dispute&entityId=" + disputeId, admin.accessToken())
                .andExpect(status().isOk()));
        assertThat(logs.get("content")).hasSize(1);
        JsonNode entry = logs.get("content").get(0);
        assertThat(entry.get("action").asText()).isEqualTo("DISPUTE_RESOLVED");
        assertThat(entry.get("actorId").asText()).isEqualTo(admin.userId().toString());
        assertThat(entry.get("after").get("decision").asText()).isEqualTo("SPLIT");
        assertThat(entry.get("after").get("brandSharePercent").asText()).isEqualTo("50");
        // le journal est en écriture seule, même pour un accès SQL direct
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_logs WHERE entity_id = ?", UUID.fromString(disputeId)))
                .hasMessageContaining("append-only");
    }
}
