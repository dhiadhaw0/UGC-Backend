package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Litiges d'une campagne UGC et remboursement d'un seul créateur après l'activation (argent : à relire). Règles : seule la
 * part du créateur concerné est gelée ; la marque est remboursée EN TOTALITÉ (sans frais, commission comprise) quand elle
 * gagne ; le grand livre reste équilibré après chaque scénario.
 */
class CampaignDisputeIT extends AbstractUgcTest {

    private ResultActions open(Account who, Participant p, String reason) throws Exception {
        return postJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/disputes", who.accessToken(), Map.of("reason", reason));
    }

    private String opened(Account who, Participant p) throws Exception {
        return body(open(who, p, "Contenu non conforme au brief").andExpect(status().isCreated())).get("id").asText();
    }

    private BigDecimal feePercent() {
        return new BigDecimal(jdbc.queryForObject("SELECT value FROM platform_settings WHERE key = 'platform_fee_percent'", String.class));
    }

    private BigDecimal percentOf(String amount, BigDecimal percent) {
        return new BigDecimal(amount).multiply(percent).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
    }

    private String splitStatus(UUID paymentId, Participant p) {
        return jdbc.queryForObject("SELECT status FROM payment_splits WHERE payment_id = ? AND creator_id = ?", String.class, paymentId, p.creatorId());
    }

    private BigDecimal refunded(UUID paymentId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", BigDecimal.class, paymentId);
    }

    private ResultActions refundCreator(Account who, Participant p, String key, String reason) throws Exception {
        var request = MockMvcRequestBuilders.post("/api/v1/admin/ugc/campaign-creators/" + p.campaignCreatorId() + "/refund");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return perform(request, who.accessToken(), Map.of("reason", reason));
    }

    // ------------------------------------------------------------------ ouverture et gel

    @Test
    void aDisputeFreezesOnlyTheShareOfThatCreator() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        String content0 = deliver(p0, "FINAL");
        String content1 = deliver(p1, "FINAL");

        JsonNode dispute = body(open(f.brand(), p0, "Contenu non conforme").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.campaignCreatorId").value(p0.campaignCreatorId())));
        assertThat(dispute.hasNonNull("bookingId")).isFalse();

        approveContent(f.brand(), content0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FUNDS_FROZEN"));
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("ACCEPTED");
        approveContent(f.brand(), content1).andExpect(status().isOk()); // les autres créateurs continuent
        assertThat(creatorStatus(p1.campaignCreatorId())).isEqualTo("PAID");
        // gains d'un créateur de campagne : sa part est libérée, celle du créateur en litige reste en séquestre
        JsonNode paid = body(getJson("/api/v1/creators/me/earnings", p1.account().accessToken()).andExpect(status().isOk()));
        JsonNode paidItem = paid.get("items").get("content").get(0);
        assertThat(paidItem.get("source").asText()).isEqualTo("CAMPAIGN");
        assertThat(paidItem.get("campaignId").asText()).isEqualTo(f.id());
        assertThat(paidItem.get("campaignName").asText()).isNotBlank();
        assertThat(paidItem.get("status").asText()).isEqualTo("RELEASED");
        assertThat(paid.get("totals").get(0).get("released").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        JsonNode frozen = body(getJson("/api/v1/creators/me/earnings", p0.account().accessToken()).andExpect(status().isOk()));
        assertThat(frozen.get("totals").get(0).get("inEscrow").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        assertThat(frozen.get("totals").get(0).get("released").decimalValue()).isEqualByComparingTo("0");
        // la marque peut toujours demander une révision pendant le litige
        reviseContent(f.brand(), content0, "Merci de reprendre le plan 2").andExpect(status().isOk());
    }

    @Test
    void openingADisputeIsRestrictedToThePartiesAndToFundsStillInEscrow() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);

        open(f.participants().get(2).account(), p0, "Intrusion").andExpect(status().isNotFound()); // un autre créateur
        open(registerBrand("Autre marque"), p0, "Intrusion").andExpect(status().isNotFound());
        open(adminAccount(), p0, "Admin").andExpect(status().isForbidden());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/disputes", f.brand().accessToken(), Map.of()).andExpect(status().isBadRequest());

        String disputeId = opened(p0.account(), p0); // le créateur concerné peut ouvrir
        open(f.brand(), p0, "Doublon").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DISPUTE_ALREADY_OPEN"));

        // lecture : la marque et le créateur concerné relisent le litige ; un autre créateur, une autre marque : 404
        for (Account party : new Account[]{f.brand(), p0.account(), adminAccount()}) {
            getJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/disputes", party.accessToken())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(disputeId))
                    .andExpect(jsonPath("$[0].status").value("OPEN"));
        }
        getJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/disputes", f.participants().get(2).account().accessToken())
                .andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/disputes", registerBrand("Autre marque 2").accessToken())
                .andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaign-creators/" + p1.campaignCreatorId() + "/disputes", f.brand().accessToken())
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        // un créateur déjà payé n'a plus de fonds en séquestre
        approveContent(f.brand(), deliver(p1, "FINAL")).andExpect(status().isOk());
        open(f.brand(), p1, "Trop tard").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_IN_ESCROW"));
    }

    // ------------------------------------------------------------------ décisions

    @Test
    void whenTheBrandWinsItsShareIsRefundedInFullAndTheCreatorIsRemoved() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        String disputeId = opened(p0.account(), p0);
        Account admin = adminAccount();
        postJson("/api/v1/admin/disputes/" + disputeId + "/review", admin.accessToken(), null).andExpect(status().isOk());

        adminResolve(admin, disputeId, "BRAND", null);

        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("REMOVED");
        assertThat(splitStatus(paymentId, p0)).isEqualTo("REFUNDED");
        assertThat(refunded(paymentId)).isEqualByComparingTo("100"); // totalité, commission de la plateforme comprise
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("200");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("0"); // rien retenu
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED"); // les deux autres parts sont toujours en séquestre
        assertThat(notificationTypes(p0.account())).contains("DISPUTE_RESOLVED", "UGC_CREATOR_REMOVED");
        assertThat(notificationTypes(f.brand())).contains("DISPUTE_RESOLVED", "PAYMENT_REFUNDED", "DISPUTE_OPENED");
        // le créateur retiré quitte la conversation de l'équipe et ne peut plus livrer
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversation_participants cp JOIN conversations c ON c.id = cp.conversation_id "
                + "WHERE c.ugc_campaign_id = ?::uuid AND cp.user_id = ?::uuid", Long.class, f.id(), p0.account().userId().toString())).isZero();
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/uploads/presign", p0.account().accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isConflict());
        // le litige est clos : on ne peut pas le résoudre deux fois
        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", admin.accessToken(),
                Map.of("decision", "CREATOR", "resolution", "Encore")).andExpect(status().isConflict());

        // la campagne continue avec les deux autres créateurs et se termine normalement
        approveContent(f.brand(), deliver(f.participants().get(1), "FINAL")).andExpect(status().isOk());
        approveContent(f.brand(), deliver(f.participants().get(2), "FINAL")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM ugc_campaigns WHERE id = ?::uuid", String.class, f.id())).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void whenTheCreatorWinsTheShareIsReleasedWithTheCommission() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        String disputeId = opened(f.brand(), p0);

        adminResolve(adminAccount(), disputeId, "CREATOR", null);

        BigDecimal fee = percentOf("100", feePercent());
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("PAID");
        assertThat(splitStatus(paymentId, p0)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo(new BigDecimal("100").subtract(fee));
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo(fee);
        assertThat(refunded(paymentId)).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(notificationTypes(p0.account())).contains("PAYMENT_RELEASED", "DISPUTE_RESOLVED");
    }

    @Test
    void aSplitDecisionRefundsTheBrandSharePercentAndReleasesTheRest() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        String disputeId = opened(f.brand(), p0);

        adminResolve(adminAccount(), disputeId, "SPLIT", 40);

        BigDecimal fee = percentOf("60", feePercent()); // la commission ne porte que sur la part libérée
        assertThat(refunded(paymentId)).isEqualByComparingTo("40");
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("PAID");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo(new BigDecimal("60").subtract(fee));
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo(fee);
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("200"); // les deux autres parts
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        postJson("/api/v1/admin/disputes/" + opened(f.brand(), f.participants().get(1)) + "/resolve", adminAccount().accessToken(),
                Map.of("decision", "SPLIT", "resolution", "x")).andExpect(status().isBadRequest()); // le pourcentage est obligatoire
    }

    @Test
    void aSplitToTheLimitStillBalancesToTheCent() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        String disputeId = opened(f.brand(), p0);
        // le pourcentage est borné à ]0 ; 100[ : 100 % se décide avec BRAND
        postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", adminAccount().accessToken(),
                Map.of("decision", "SPLIT", "resolution", "x", "brandSharePercent", 100)).andExpect(status().isBadRequest());

        adminResolve(adminAccount(), disputeId, "SPLIT", 99); // 99 % : 99 € remboursés, 1 € libéré

        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("PAID");
        assertThat(refunded(paymentId)).isEqualByComparingTo("99");
        assertThat(ledgerBalance(paymentId, "CREATOR").add(ledgerBalance(paymentId, "PLATFORM"))).isEqualByComparingTo("1");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void theAdminListShowsCampaignDisputes() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p0 = f.participants().get(0);
        String disputeId = opened(f.brand(), p0);

        JsonNode list = body(getJson("/api/v1/admin/disputes?status=OPEN", adminAccount().accessToken()).andExpect(status().isOk())).get("content");
        boolean found = false;
        for (JsonNode d : list) {
            if (d.get("id").asText().equals(disputeId)) {
                found = true;
                assertThat(d.get("campaignCreatorId").asText()).isEqualTo(p0.campaignCreatorId());
                assertThat(d.hasNonNull("bookingId")).isFalse();
            }
        }
        assertThat(found).isTrue();
    }

    // ------------------------------------------------------------------ remboursement d'un seul créateur

    @Test
    void anAdministratorRefundsOneCreatorInFullAndTheCallIsIdempotent() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Participant p0 = f.participants().get(0);
        Account admin = adminAccount();

        refundCreator(admin, p0, null, "Créateur injoignable").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        JsonNode first = body(refundCreator(admin, p0, "refund-p0", "Créateur injoignable").andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(100.0)));
        JsonNode replay = body(refundCreator(admin, p0, "refund-p0", "Créateur injoignable").andExpect(status().isOk()));

        assertThat(replay.get("id").asText()).isEqualTo(first.get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refunds WHERE payment_id = ?", Long.class, paymentId)).isEqualTo(1L);
        assertThat(refunded(paymentId)).isEqualByComparingTo("100");
        assertThat(creatorStatus(p0.campaignCreatorId())).isEqualTo("REMOVED");
        assertThat(splitStatus(paymentId, p0)).isEqualTo("REFUNDED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("200");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'UGC_CREATOR_REFUNDED'", Long.class)).isPositive();
        assertThat(notificationTypes(p0.account())).contains("UGC_CREATOR_REMOVED");
        // une seconde demande (autre clé) : plus rien en séquestre pour ce créateur
        refundCreator(admin, p0, "refund-p0-bis", "Encore").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_IN_ESCROW"));
    }

    @Test
    void theRefundOfACreatorIsAdminOnlyAndBlockedByDisputesAndPayments() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        Account admin = adminAccount();

        refundCreator(f.brand(), p0, "k1", "Non").andExpect(status().isForbidden());
        refundCreator(p0.account(), p0, "k2", "Non").andExpect(status().isForbidden());
        postJson("/api/v1/admin/ugc/campaign-creators/" + p0.campaignCreatorId() + "/refund", admin.accessToken(), Map.of()).andExpect(status().isBadRequest());
        perform(MockMvcRequestBuilders.post("/api/v1/admin/ugc/campaign-creators/" + UUID.randomUUID() + "/refund").header("Idempotency-Key", "k3"),
                admin.accessToken(), Map.of("reason", "x")).andExpect(status().isNotFound());

        opened(f.brand(), p0); // un litige ouvert : il se règle par sa propre décision
        refundCreator(admin, p0, "k4", "Raison").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DISPUTE_OPEN"));

        approveContent(f.brand(), deliver(p1, "FINAL")).andExpect(status().isOk()); // déjà payé
        refundCreator(admin, p1, "k5", "Raison").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_IN_ESCROW"));
    }

    @Test
    void removingTheLastPendingCreatorsClosesTheCampaignOnceTheOthersArePaid() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        UUID paymentId = campaignPaymentId(f.id());
        Account admin = adminAccount();
        approveContent(f.brand(), deliver(f.participants().get(0), "FINAL")).andExpect(status().isOk());
        approveContent(f.brand(), deliver(f.participants().get(1), "FINAL")).andExpect(status().isOk());

        refundCreator(admin, f.participants().get(2), "last", "Abandon").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT status FROM ugc_campaigns WHERE id = ?::uuid", String.class, f.id())).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(refunded(paymentId)).isEqualByComparingTo("100");
    }
}
