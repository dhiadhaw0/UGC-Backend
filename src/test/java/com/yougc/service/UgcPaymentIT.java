package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dépôt unique de la marque, un escrow par créateur de campagne, annulation et remboursement. */
class UgcPaymentIT extends AbstractUgcTest {

    private org.springframework.test.web.servlet.ResultActions payRaw(Account brand, String campaignId, String key) throws Exception {
        return perform(MockMvcRequestBuilders.post("/api/v1/ugc/campaigns/" + campaignId + "/pay").header("Idempotency-Key", key),
                brand.accessToken(), null);
    }

    @Test
    void theDepositFundsOneEscrowPerCreatorAndActivatesTheCampaign() throws Exception {
        FundedCampaign f = fundedCampaign(4, 100, false);
        UUID paymentId = campaignPaymentId(f.id());

        assertThat(campaignStatus(f.id())).isEqualTo("ACTIVE");
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(jdbc.queryForObject("SELECT amount FROM payments WHERE id = ?", BigDecimal.class, paymentId)).isEqualByComparingTo("400");
        assertThat(jdbc.queryForObject("SELECT booking_id FROM payments WHERE id = ?", UUID.class, paymentId)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE payment_id = ? AND campaign_creator_id IS NOT NULL AND booking_member_id IS NULL",
                Integer.class, paymentId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM payment_splits WHERE payment_id = ?", BigDecimal.class, paymentId)).isEqualByComparingTo("400");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("400");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");

        JsonNode payment = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/payment", f.brand().accessToken()).andExpect(status().isOk()));
        assertThat(payment.get("splits")).hasSize(4);
        assertThat(payment.get("escrowBalance").decimalValue()).isEqualByComparingTo("400");

        // les échéances de livraison courent depuis l'activation (14 jours) ; les créateurs sont prévenus
        JsonNode first = campaignCreators(f.brand(), f.id(), "ACCEPTED").get(0);
        assertThat(Duration.between(java.time.Instant.parse(first.get("deliveryDeadline").asText()), clock.instant().plus(Duration.ofDays(14))).abs())
                .isLessThan(Duration.ofSeconds(1)); // la base garde la microseconde
        assertThat(countOf(notificationTypes(f.participants().get(0).account()), "UGC_CAMPAIGN_ACTIVE")).isEqualTo(1);
        JsonNode history = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/history", f.brand().accessToken()));
        assertThat(history.get(history.size() - 1).get("to").asText()).isEqualTo("ACTIVE");
        // le créateur ne voit pas le paiement de la marque
        getJson("/api/v1/ugc/campaigns/" + f.id() + "/payment", f.participants().get(0).account().accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void theDepositNeedsEnoughAcceptedCreatorsAndAMatchingCampaign() throws Exception {
        ugcCreators(4, 100, 20_000);
        Account brand = registerBrand("Early payer");
        String id = createCampaign(brand, 4, 500, false);
        payRaw(brand, id, "k-early").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_READY_FOR_PAYMENT"));
        matchCampaign(brand, id);
        sendAllOffers(brand, id);
        payRaw(brand, id, "k-none").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_CREATORS"));

        List<JsonNode> pending = campaignCreators(brand, id, "PENDING");
        for (int i = 0; i < 2; i++) {
            respond(accountOfCreator(UUID.fromString(pending.get(i).get("creatorId").asText())), pending.get(i).get("id").asText(), true).andExpect(status().isOk());
        }
        payRaw(brand, id, "k-two").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_CREATORS"));
        // refus des exigences : aucune offre n'a été retirée par une tentative refusée
        assertThat(campaignCreators(brand, id, "PENDING")).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE ugc_campaign_id = ?", Integer.class, UUID.fromString(id))).isZero();

        // sans Idempotency-Key, la route refuse
        postJson("/api/v1/ugc/campaigns/" + id + "/pay", brand.accessToken(), null).andExpect(status().is4xxClientError());
        payRaw(registerBrand("Stranger"), id, "k-x").andExpect(status().isNotFound());
        payRaw(accountOfCreator(UUID.fromString(pending.get(0).get("creatorId").asText())), id, "k-y").andExpect(status().isForbidden());
    }

    @Test
    void fundingFreezesTheTeamAndWithdrawsOutstandingOffers() throws Exception {
        ugcCreators(5, 100, 20_000);
        Account brand = registerBrand("Freezer");
        String id = createCampaign(brand, 5, 600, false);
        matchCampaign(brand, id);
        sendAllOffers(brand, id);
        List<JsonNode> pending = campaignCreators(brand, id, "PENDING");
        for (int i = 0; i < 4; i++) { // le cinquième ne répond pas
            respond(accountOfCreator(UUID.fromString(pending.get(i).get("creatorId").asText())), pending.get(i).get("id").asText(), true).andExpect(status().isOk());
        }
        JsonNode silent = pending.get(4);
        fund(brand, id);

        assertThat(creatorStatus(silent.get("id").asText())).isEqualTo("REPLACED");
        assertThat(jdbc.queryForObject("SELECT amount FROM payments WHERE ugc_campaign_id = ?", BigDecimal.class, UUID.fromString(id))).isEqualByComparingTo("400");
        // trop tard pour accepter : l'équipe est figée
        respond(accountOfCreator(UUID.fromString(silent.get("creatorId").asText())), silent.get("id").asText(), true)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_NOT_OPEN"));
        // le créateur retiré n'a aucune part et n'est pas pénalisé
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE creator_id = ?", Integer.class, UUID.fromString(silent.get("creatorId").asText()))).isZero();
        assertThat(jdbc.queryForObject("SELECT reliability_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class,
                UUID.fromString(silent.get("creatorId").asText()))).isEqualByComparingTo("100");
    }

    @Test
    void payingIsIdempotentAndWebhookReplaysDoNothing() throws Exception {
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Idem");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        offerAndAcceptAll(brand, id);

        JsonNode first = body(payRaw(brand, id, "same-key").andExpect(status().isOk()));
        JsonNode replay = body(payRaw(brand, id, "same-key").andExpect(status().isOk()));
        JsonNode otherKey = body(payRaw(brand, id, "another-key").andExpect(status().isOk())); // paiement en attente : retrouvé
        assertThat(replay.get("paymentIntentId").asText()).isEqualTo(first.get("paymentIntentId").asText());
        assertThat(otherKey.get("paymentIntentId").asText()).isEqualTo(first.get("paymentIntentId").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE ugc_campaign_id = ?", Integer.class, UUID.fromString(id))).isEqualTo(1);

        String event = succeeded(newEventId(), first.get("paymentIntentId").asText(), 30_000);
        webhook(event).andExpect(status().isOk());
        webhook(event).andExpect(status().isOk()); // même événement : ignoré
        UUID paymentId = campaignPaymentId(id);
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("300");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE payment_id = ?", Integer.class, paymentId)).isEqualTo(3);
        payRaw(brand, id, "after").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_PROCESSED"));
    }

    @Test
    void cancellingAFundedCampaignRefundsTheEscrow() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());

        postJson("/api/v1/ugc/campaigns/" + f.id() + "/cancel", registerBrand("Intruder").accessToken(), null).andExpect(status().isNotFound());
        postJson("/api/v1/ugc/campaigns/" + f.id() + "/cancel", f.participants().get(0).account().accessToken(), null).andExpect(status().isForbidden());
        postJson("/api/v1/ugc/campaigns/" + f.id() + "/cancel", f.brand().accessToken(), java.util.Map.of("reason", "Budget gelé"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", BigDecimal.class, paymentId)).isEqualByComparingTo("300");
        assertThat(countOf(notificationTypes(f.brand()), "PAYMENT_REFUNDED")).isEqualTo(1);
        assertThat(countOf(notificationTypes(f.participants().get(0).account()), "UGC_CAMPAIGN_CANCELLED")).isEqualTo(1);
        postJson("/api/v1/ugc/campaigns/" + f.id() + "/cancel", f.brand().accessToken(), null).andExpect(status().isConflict()); // déjà annulée
        // plus rien ne se livre ni ne se libère
        postJson("/api/v1/ugc/campaign-creators/" + f.participants().get(0).campaignCreatorId() + "/uploads/presign",
                f.participants().get(0).account().accessToken(), java.util.Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isConflict());
    }

    @Test
    void cancellingBeforePaymentWithdrawsTheOffers() throws Exception {
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Canceller");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        sendAllOffers(brand, id);
        postJson("/api/v1/ugc/campaigns/" + id + "/cancel", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(campaignCreators(brand, id, "REPLACED")).hasSize(3);
        assertThat(campaignCreators(brand, id, "PENDING")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments WHERE ugc_campaign_id = ?", Integer.class, UUID.fromString(id))).isZero();
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isConflict());
    }

    @Test
    void cancellingWhilePaymentIsPendingCancelsThePaymentIntent() throws Exception {
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Hesitant");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        offerAndAcceptAll(brand, id);
        payRaw(brand, id, "pending-pay").andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + id + "/cancel", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE ugc_campaign_id = ?", String.class, UUID.fromString(id))).isEqualTo("FAILED");
        assertThat(stripeCalls("/v1/payment_intents").size()).isPositive();
    }

    @Test
    void cancellingTheCampaignAfterTheWebhookRaceRefundsImmediately() throws Exception {
        ugcCreators(3, 100, 20_000);
        Account brand = registerBrand("Racer");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        offerAndAcceptAll(brand, id);
        JsonNode pi = body(payRaw(brand, id, "race").andExpect(status().isOk()));
        // l'annulation passe entre la création du PaymentIntent et le paiement : on simule le statut annulé en base
        jdbc.update("UPDATE ugc_campaigns SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(id));
        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), 30_000)).andExpect(status().isOk());
        UUID paymentId = campaignPaymentId(id);
        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }
}
