package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Livraison DRAFT → révisions → FINAL, libération par créateur, progression de la campagne, scores. */
class UgcDeliveryIT extends AbstractUgcTest {

    @Test
    void draftThenFinalReleaseEachCreatorsShareAndCompleteTheCampaign() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        Participant p2 = f.participants().get(2);

        // p0 : DRAFT, révision, nouveau fichier, approbation, puis FINAL
        String draft = deliver(p0, "DRAFT");
        String draftKeyBefore = jdbc.queryForObject("SELECT storage_key FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(draft));
        submitContent(p0, "FINAL", uploadContent(p0, 2048)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_NOT_APPROVED"));
        reviseContent(f.brand(), draft, "Plus de lumière").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVISION"))
                .andExpect(jsonPath("$.revisionCount").value(1)).andExpect(jsonPath("$.reviewComment").value("Plus de lumière"));
        assertThat(countOf(notificationTypes(p0.account()), "UGC_REVISION_REQUESTED")).isEqualTo(1);
        String redone = body(submitContent(p0, "DRAFT", uploadContent(p0, 4096)).andExpect(status().isCreated())).get("id").asText();
        assertThat(redone).isEqualTo(draft); // même emplacement, compteur conservé
        assertThat(jdbc.queryForObject("SELECT storage_key FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(draft))).isNotEqualTo(draftKeyBefore);
        assertThat(jdbc.queryForObject("SELECT revision_count FROM ugc_deliverables WHERE id = ?", Integer.class, UUID.fromString(draft))).isEqualTo(1);
        approveContent(f.brand(), draft).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("ACCEPTED"); // un DRAFT n'ouvre aucun paiement
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("0");

        String finalP0 = deliver(p0, "FINAL");
        assertThat(countOf(notificationTypes(f.brand()), "UGC_DELIVERABLE_SUBMITTED")).isEqualTo(3); // DRAFT, nouveau DRAFT, FINAL
        assertThat(campaignStatus(f.id())).isEqualTo("ACTIVE"); // les autres n'ont pas livré
        approveContent(f.brand(), finalP0).andExpect(status().isOk());

        // la part de p0 est libérée : 200 € − 15 % = 170 €, commission 30 €
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("PAID");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("170");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("30");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("400");
        assertThat(paymentStatus(paymentId)).isEqualTo("PARTIALLY_RELEASED");
        List<String> p0Notifications = notificationTypes(p0.account());
        assertThat(countOf(p0Notifications, "UGC_DELIVERABLE_APPROVED")).isEqualTo(2);
        assertThat(countOf(p0Notifications, "PAYMENT_RELEASED")).isEqualTo(1);

        // p1 livre directement un FINAL (sans DRAFT) ; p2 aussi : quand tous ont livré, la campagne passe en REVIEWING
        String finalP1 = deliver(p1, "FINAL");
        assertThat(campaignStatus(f.id())).isEqualTo("ACTIVE");
        String finalP2 = deliver(p2, "FINAL");
        assertThat(campaignStatus(f.id())).isEqualTo("REVIEWING");
        approveContent(f.brand(), finalP1).andExpect(status().isOk());
        assertThat(campaignStatus(f.id())).isEqualTo("REVIEWING");
        approveContent(f.brand(), finalP2).andExpect(status().isOk());

        // tout est approuvé et payé : COMPLETED, dépôt libéré, grand livre équilibré
        assertThat(campaignStatus(f.id())).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("510");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("90");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        JsonNode history = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/history", f.brand().accessToken()));
        assertThat(history.toString()).contains("REVIEWING").contains("COMPLETED");
        JsonNode d = dashboard(f.brand(), f.id());
        assertThat(d.get("progressPercent").asInt()).isEqualTo(100);
        assertThat(d.get("releasedAmount").decimalValue()).isEqualByComparingTo("600");
        assertThat(d.get("creatorsByStatus").get("PAID").asLong()).isEqualTo(3);

        // approuver deux fois ne paie pas deux fois
        approveContent(f.brand(), finalP0).andExpect(status().isConflict());
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("510");
        assertThat(stripeCalls("/v1/transfers")).hasSize(3);
    }

    @Test
    void revisionsAreCappedPerContent() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String finalId = deliver(p, "FINAL");
        for (int round = 1; round <= 2; round++) { // max_revisions_per_deliverable = 2
            reviseContent(f.brand(), finalId, "Round " + round).andExpect(status().isOk()).andExpect(jsonPath("$.revisionCount").value(round));
            submitContent(p, "FINAL", uploadContent(p, 2048)).andExpect(status().isCreated());
        }
        reviseContent(f.brand(), finalId, "Round 3").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REVISION_LIMIT_REACHED"));
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(finalId))).isEqualTo("PENDING");
        approveContent(f.brand(), finalId).andExpect(status().isOk());
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("PAID");
    }

    @Test
    void aNewFileIsOnlyAcceptedAfterARevisionRequest() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String draft = deliver(p, "DRAFT");
        submitContent(p, "DRAFT", uploadContent(p, 2048)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DELIVERABLE_NOT_OPEN"));
        approveContent(f.brand(), draft).andExpect(status().isOk());
        submitContent(p, "DRAFT", uploadContent(p, 2048)).andExpect(status().isConflict());
        approveContent(f.brand(), draft).andExpect(status().isConflict()); // déjà approuvé
        reviseContent(f.brand(), draft, "trop tard").andExpect(status().isConflict());
        deliver(p, "FINAL");
        submitContent(p, "DRAFT", uploadContent(p, 2048)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_AFTER_FINAL"));
        submitContent(p, "FINAL", uploadContent(p, 2048)).andExpect(status().isConflict());
        reviseContent(f.brand(), draft, " ").andExpect(status().isBadRequest());
    }

    @Test
    void rawFilesAreHiddenFromTheBrandUntilTheCreatorIsPaid() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String raw = deliver(p, "RAW");
        String fin = deliver(p, "FINAL");
        String listUrl = "/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/deliverables";

        assertThat(body(getJson(listUrl, p.account().accessToken()))).hasSize(2);
        JsonNode brandView = body(getJson(listUrl, f.brand().accessToken()).andExpect(status().isOk()));
        assertThat(brandView).hasSize(1);
        assertThat(brandView.get(0).get("type").asText()).isEqualTo("FINAL");
        approveContent(f.brand(), raw).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RAW_NOT_REVIEWED"));
        reviseContent(f.brand(), raw, "non").andExpect(status().isConflict());

        approveContent(f.brand(), fin).andExpect(status().isOk());
        assertThat(body(getJson(listUrl, f.brand().accessToken()))).hasSize(2); // payé : les RAW sont visibles
    }

    @Test
    void deliveryIsLimitedToTheCreatorOfTheCampaignWithTheirOwnFiles() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        String key0 = uploadContent(p0, 1024);

        submitContent(p1, "FINAL", key0).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FOREIGN_STORAGE_KEY"));
        submitContent(p0, "FINAL", "ugc/" + f.id() + "/" + p0.campaignCreatorId() + "/ghost.png").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));
        submitContent(p0, "FINAL", "../../etc/passwd").andExpect(status().isForbidden());
        // un autre créateur ni la marque ne livrent à la place de p0
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/deliverables", p1.account().accessToken(),
                Map.of("storageKey", key0, "type", "FINAL")).andExpect(status().isNotFound());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/deliverables", f.brand().accessToken(),
                Map.of("storageKey", key0, "type", "FINAL")).andExpect(status().isForbidden());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/uploads/presign", p0.account().accessToken(),
                Map.of("contentType", "application/x-msdownload", "sizeBytes", 100)).andExpect(status().is4xxClientError());

        String id = body(submitContent(p0, "FINAL", key0).andExpect(status().isCreated())).get("id").asText();
        submitContent(p0, "RAW", key0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_ALREADY_SUBMITTED"));

        // revue réservée à la marque de la campagne
        approveContent(p0.account(), id).andExpect(status().isForbidden());
        approveContent(registerBrand("Other brand"), id).andExpect(status().isNotFound());
        reviseContent(registerBrand("Other brand 2"), id, "non").andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/deliverables", p1.account().accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/deliverables", registerBrand("Other brand 3").accessToken())
                .andExpect(status().isNotFound());
        approveContent(f.brand(), UUID.randomUUID().toString()).andExpect(status().isNotFound());
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("ACCEPTED");
    }

    @Test
    void silentBrandsAreAutoApprovedAfterSevenDaysAndTheCreatorIsPaid() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p = f.participants().get(0);
        String fin = deliver(p, "FINAL");

        clock.advance(Duration.ofDays(6).plusHours(23));
        ugcDeliveryService.autoApproveDue();
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(fin))).isEqualTo("PENDING");
        clock.advance(Duration.ofHours(2));
        assertThat(ugcDeliveryService.autoApproveDue()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(fin))).isEqualTo("APPROVED");
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("PAID");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("85");
        assertThat(countOf(notificationTypes(p.account()), "UGC_DELIVERABLE_APPROVED")).isEqualTo(1);
        assertThat(ugcDeliveryService.autoApproveDue()).isZero(); // rejouer ne paie pas deux fois
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("85");
    }

    @Test
    void contentUnderRevisionIsNeverAutoApproved() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String fin = deliver(p, "FINAL");
        reviseContent(f.brand(), fin, "À refaire").andExpect(status().isOk());
        clock.advance(Duration.ofDays(10));
        ugcDeliveryService.autoApproveDue();
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_deliverables WHERE id = ?", String.class, UUID.fromString(fin))).isEqualTo("REVISION");
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("ACCEPTED");
    }

    @Test
    void deadlineRemindersAreSentOncePerThresholdToCreatorsWhoHaveNotDelivered() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant early = f.participants().get(0);
        Participant late1 = f.participants().get(1);
        Instant deadline = clock.instant().plus(Duration.ofDays(14));

        clock.advance(Duration.between(clock.instant(), deadline.minus(Duration.ofHours(60))));
        ugcDeliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(late1.account()), "DEADLINE_REMINDER")).isZero();

        clock.advance(Duration.ofHours(13)); // 47 h avant
        ugcDeliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(late1.account()), "DEADLINE_REMINDER")).isEqualTo(1);
        assertThat(countOf(notificationTypes(early.account()), "DEADLINE_REMINDER")).isEqualTo(1);
        assertThat(countOf(notificationTypes(f.brand()), "DEADLINE_REMINDER")).isZero();
        ugcDeliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(late1.account()), "DEADLINE_REMINDER")).isEqualTo(1); // pas de doublon

        deliver(early, "FINAL"); // livré avant le second palier : plus relancé
        clock.advance(Duration.ofHours(24)); // 23 h avant
        ugcDeliveryService.sendDeadlineReminders();
        assertThat(countOf(notificationTypes(late1.account()), "DEADLINE_REMINDER")).isEqualTo(2);
        assertThat(countOf(notificationTypes(early.account()), "DEADLINE_REMINDER")).isEqualTo(1);
    }

    @Test
    void aLateDeliveryLowersTheReliabilityScore() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant onTime = f.participants().get(0);
        Participant late = f.participants().get(1);
        approveContent(f.brand(), deliver(onTime, "FINAL")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT reliability_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, onTime.creatorId()))
                .isEqualByComparingTo("100");

        clock.advance(Duration.ofDays(15)); // l'échéance de 14 jours est dépassée
        approveContent(f.brand(), deliver(late, "FINAL")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT reliability_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, late.creatorId()))
                .isEqualByComparingTo("90"); // 100 − 10 × 1 retard
        assertThat(jdbc.queryForObject("SELECT late_deliveries FROM creator_score_history WHERE creator_id = ?", Integer.class, late.creatorId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT delivery_time_days FROM ugc_creator_profiles WHERE creator_id = ?", Integer.class, late.creatorId())).isGreaterThanOrEqualTo(14);
    }

    @Test
    void nothingIsDeliveredOnceTheCreatorIsPaidOrBeforeTheCampaignIsFunded() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        approveContent(f.brand(), deliver(p, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/uploads/presign", p.account().accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_DELIVERABLE"));
        submitContent(p, "RAW", "ugc/" + f.id() + "/" + p.campaignCreatorId() + "/late.png").andExpect(status().isConflict());

        // campagne pas encore financée : la livraison est fermée
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Unfunded");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        List<Participant> accepted = offerAndAcceptAll(brand, id);
        postJson("/api/v1/ugc/campaign-creators/" + accepted.get(0).campaignCreatorId() + "/uploads/presign", accepted.get(0).account().accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_ACTIVE"));
    }
}
