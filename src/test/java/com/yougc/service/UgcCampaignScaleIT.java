package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Porte de la phase 7 (spec section 12) : une campagne de 120 créateurs, de l'assistant jusqu'à COMPLETED — offres
 * à 50 par minute, dépôt unique, un escrow par créateur, 120 libérations, grand livre équilibré.
 */
class UgcCampaignScaleIT extends AbstractUgcTest {

    @Test
    void aCampaignOf120CreatorsRunsFromOffersToCompletion() throws Exception {
        List<UUID> pool = ugcCreators(125, 100, 20_000); // 5 de plus que nécessaire : les remplaçants potentiels
        Account brand = registerBrand("Big Campaign");
        String id = createCampaign(brand, 120, 14_400, false);
        matchCampaign(brand, id);
        assertThat(campaignCreators(brand, id, "PENDING")).hasSize(120);
        assertThat(dashboard(brand, id).get("committedAmount").decimalValue()).isEqualByComparingTo("12000");

        // 120 offres : 50 + 50 + 20 sur trois minutes simulées
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(offerService.dispatchQueued()).isEqualTo(50);
        assertThat(offerService.dispatchQueued()).isZero();
        clock.advance(java.time.Duration.ofSeconds(61));
        assertThat(offerService.dispatchQueued()).isEqualTo(50);
        clock.advance(java.time.Duration.ofSeconds(61));
        assertThat(offerService.dispatchQueued()).isEqualTo(20);
        assertThat(dashboard(brand, id).get("offersSent").asLong()).isEqualTo(120);

        // tous acceptent
        List<Participant> team = new java.util.ArrayList<>();
        for (JsonNode c : campaignCreators(brand, id, "PENDING")) {
            UUID creatorId = UUID.fromString(c.get("creatorId").asText());
            Participant p = new Participant(creatorId, accountOfCreator(creatorId), c.get("id").asText());
            respond(p.account(), p.campaignCreatorId(), true).andExpect(status().isOk());
            team.add(p);
        }
        assertThat(team).hasSize(120);
        assertThat(new HashSet<>(team.stream().map(Participant::creatorId).toList())).hasSize(120);

        // dépôt unique de 12 000 € ; un escrow par créateur
        fund(brand, id);
        UUID paymentId = campaignPaymentId(id);
        assertThat(campaignStatus(id)).isEqualTo("ACTIVE");
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(jdbc.queryForObject("SELECT amount FROM payments WHERE id = ?", BigDecimal.class, paymentId)).isEqualByComparingTo("12000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE payment_id = ?", Integer.class, paymentId)).isEqualTo(120);
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("12000");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");

        // chacun livre son contenu FINAL ; la marque approuve et chaque part est libérée séparément
        Set<String> deliverables = new HashSet<>();
        for (Participant p : team) {
            deliverables.add(deliver(p, "FINAL"));
        }
        assertThat(campaignStatus(id)).isEqualTo("REVIEWING");
        int approved = 0;
        for (String d : deliverables) {
            approveContent(brand, d).andExpect(status().isOk());
            approved++;
            if (approved == 60) {
                assertThat(paymentStatus(paymentId)).isEqualTo("PARTIALLY_RELEASED");
                assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("6000");
            }
        }

        assertThat(campaignStatus(id)).isEqualTo("COMPLETED");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("10200"); // 120 × (100 − 15 %)
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("1800");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'", Integer.class, paymentId)).isEqualTo(120);
        assertThat(stripeCalls("/v1/transfers")).hasSize(120);
        assertThat(campaignCreators(brand, id, "PAID")).hasSize(120);
        JsonNode d = dashboard(brand, id);
        assertThat(d.get("progressPercent").asInt()).isEqualTo(100);
        assertThat(d.get("releasedAmount").decimalValue()).isEqualByComparingTo("12000");
        assertThat(pool).hasSize(125);
    }

    @Test
    void theNumberOfCreatorsIsBoundedBetweenThreeAnd120() throws Exception {
        Account brand = registerBrand("Bounds");
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), campaignBody(121, 20_000, false)).andExpect(status().isUnprocessableEntity());
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), campaignBody(2, 400, false)).andExpect(status().isUnprocessableEntity());
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), campaignBody(3, 500, false)).andExpect(status().isCreated());
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), campaignBody(120, 20_000, false)).andExpect(status().isCreated());
    }
}
