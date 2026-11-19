package com.yougc.service;

import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Plafond de révisions, approbation automatique après 7 jours, rappels d'échéance (horloge simulée). */
class DeliveryRulesIT extends AbstractDeliveryTest {

    @Autowired
    private DeliveryService deliveryService;

    @Test
    void revisionsAreCappedByPlatformSettings() throws Exception {
        Scenario s = escrowedScenario();
        String delivery = deliveryIdOf(s, s.videographerId);

        for (int round = 1; round <= 2; round++) { // max_revisions_per_deliverable = 2
            uploadAndSubmit(s.videographer, s.bookingId);
            requestRevision(s.brand, delivery, "Encore un effort " + round).andExpect(status().isOk())
                    .andExpect(jsonPath("$.revisionCount").value(round));
        }
        uploadAndSubmit(s.videographer, s.bookingId);
        requestRevision(s.brand, delivery, "Une de plus").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REVISION_LIMIT_REACHED"));
        assertThat(deliveryStatus(delivery)).isEqualTo("UNDER_REVIEW"); // inchangée : approbation ou litige
        approve(s.brand, delivery).andExpect(status().isOk());
        assertThat(ledgerBalance(paymentIdOf(s.bookingId), "CREATOR")).isEqualByComparingTo("425");
    }

    @Test
    void theCapFollowsThePlatformSetting() throws Exception {
        Scenario s = escrowedScenario();
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'max_revisions_per_deliverable'");
        try {
            uploadAndSubmit(s.videographer, s.bookingId);
            requestRevision(s.brand, deliveryIdOf(s, s.videographerId), "non").andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("REVISION_LIMIT_REACHED"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'max_revisions_per_deliverable'");
        }
    }

    @Test
    void silentBrandsAreAutoApprovedAfterSevenDaysAndFundsAreReleased() throws Exception {
        Scenario s = escrowedScenario();
        UUID paymentId = paymentIdOf(s.bookingId);
        uploadAndSubmit(s.videographer, s.bookingId);
        uploadAndSubmit(s.audio, s.bookingId);

        clock.advance(Duration.ofDays(6).plusHours(23));
        assertThat(deliveryService.autoApproveDue()).isZero(); // pas encore 7 jours (traite aussi d'autres tests : on vérifie nos données)
        assertThat(deliveryStatus(deliveryIdOf(s, s.videographerId))).isEqualTo("UNDER_REVIEW");

        clock.advance(Duration.ofHours(2));
        deliveryService.autoApproveDue();
        assertThat(deliveryStatus(deliveryIdOf(s, s.videographerId))).isEqualTo("APPROVED");
        assertThat(deliveryStatus(deliveryIdOf(s, s.audioId))).isEqualTo("APPROVED");
        assertThat(bookingStatus(s.bookingId)).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(countOf(notificationTypes(s.videographer), "DELIVERABLE_APPROVED")).isEqualTo(1);

        // rejouer la tâche ne change rien (idempotent)
        deliveryService.autoApproveDue();
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("680");
    }

    @Test
    void deliveriesUnderRevisionAreNotAutoApproved() throws Exception {
        Scenario s = escrowedScenario();
        uploadAndSubmit(s.videographer, s.bookingId);
        String delivery = deliveryIdOf(s, s.videographerId);
        requestRevision(s.brand, delivery, "À refaire").andExpect(status().isOk());
        clock.advance(Duration.ofDays(10));
        deliveryService.autoApproveDue();
        assertThat(deliveryStatus(delivery)).isEqualTo("REVISION_REQUESTED");
    }

    @Test
    void deadlineRemindersAreSentOncePerThresholdBeforeTheTimelineEnd() throws Exception {
        Scenario s = escrowedScenario();
        LocalDate end = LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(10);
        jdbc.update("UPDATE briefs SET timeline_end = ? WHERE id = ?", end, UUID.fromString(s.briefId));
        Instant deadline = end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);

        clock.advance(Duration.between(clock.instant(), deadline.minus(Duration.ofHours(60))));
        deliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(s.videographer), "DEADLINE_REMINDER")).isZero(); // trop tôt

        clock.advance(Duration.ofHours(13)); // 47 h avant
        deliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(s.videographer), "DEADLINE_REMINDER")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.audio), "DEADLINE_REMINDER")).isEqualTo(1);
        assertThat(countOf(notificationTypes(s.brand), "DEADLINE_REMINDER")).isZero();
        deliveryService.sendDeadlineReminders(); // pas de doublon
        assertThat(countOf(notificationTypes(s.videographer), "DEADLINE_REMINDER")).isEqualTo(1);

        // l'audio livre avant le second palier : il n'est plus relancé, la vidéaste si
        uploadAndSubmit(s.audio, s.bookingId);
        clock.advance(Duration.ofHours(24)); // 23 h avant : second palier
        deliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(s.videographer), "DEADLINE_REMINDER")).isEqualTo(2);
        assertThat(countOf(notificationTypes(s.audio), "DEADLINE_REMINDER")).isEqualTo(1);
    }
}
