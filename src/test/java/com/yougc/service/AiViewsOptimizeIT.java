package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractAiTest;
import com.yougc.support.AiViewsTransformer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prévision de vues et optimisation de shortlist par le service IA. L'IA ne décide jamais seule : sa réponse est vérifiée
 * (créateurs demandés, budget, nombre) et, en cas de panne ou d'incohérence, le repli donne le même résultat qu'avant.
 */
class AiViewsOptimizeIT extends AbstractAiTest {

    private List<UUID> pool(double... prices) {
        testData.clearCreators();
        List<UUID> ids = new ArrayList<>();
        for (double price : prices) {
            ids.add(ugcCreator(price, 20_000));
        }
        return ids;
    }

    private List<Long> estimatedViews(JsonNode shortlist) {
        List<Long> views = new ArrayList<>();
        shortlist.get("entries").forEach(e -> views.add(e.get("estimatedViews").asLong()));
        return views;
    }

    private Set<String> creatorsOf(Account brand, String campaignId) throws Exception {
        Set<String> ids = new HashSet<>();
        campaignCreators(brand, campaignId, null).forEach(c -> ids.add(c.get("creatorId").asText()));
        return ids;
    }

    // ------------------------------------------------------------------ prévision de vues

    @Test
    void theViewsComeFromTheAiServiceOnlyWhenItIsOn() throws Exception {
        pool(100, 100, 100, 100, 100);
        Account brand = registerBrand("Views brand");
        String id = createCampaign(brand, 3, 1000, false);

        assertThat(estimatedViews(shortlist(brand, id))).containsOnly(20_000L); // formule locale : 20 000 × 1,0 × 1,0
        assertThat(viewsCalls()).isEmpty();

        enableAi(true);
        stubScoreOk();
        stubViewsOk();
        assertThat(estimatedViews(shortlist(brand, id))).containsOnly(20_000L * AiViewsTransformer.FACTOR);
        assertThat(viewsCalls()).hasSize(1); // les 5 créateurs partent dans un seul lot
        assertThat(jsonBody(viewsCalls().get(0)).get("creators")).hasSize(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'VIEWS' AND source = 'AI'",
                Long.class, UUID.fromString(id))).isEqualTo(5L);
    }

    @Test
    void whenTheViewsServiceFailsTheFormulaKeepsTheShortlistWorking() throws Exception {
        pool(100, 100, 100);
        Account brand = registerBrand("Views down");
        String id = createCampaign(brand, 3, 1000, false);
        enableAi(true);
        stubScoreOk();

        stubViewsStatus(503);
        assertThat(estimatedViews(shortlist(brand, id))).containsOnly(20_000L);
        stubViewsBody("{\"views\":[],\"modelVersion\":\"x\"}"); // réponse incomplète : aucun créateur prévu
        assertThat(estimatedViews(shortlist(brand, id))).containsOnly(20_000L);
        stubViewsBody("{\"views\":[{\"id\":\"" + UUID.randomUUID() + "\",\"views\":1,\"low\":0,\"high\":2}],\"modelVersion\":\"x\"}"); // inconnu
        assertThat(estimatedViews(shortlist(brand, id))).containsOnly(20_000L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'VIEWS'", Long.class,
                UUID.fromString(id))).isZero();
    }

    // ------------------------------------------------------------------ optimisation de l'équipe

    @Test
    void theAutomaticTeamWithoutTheAiIsTheBestScoresAsBefore() throws Exception {
        pool(100, 100, 100, 100, 100);
        Account brand = registerBrand("Rules team");
        String id = createCampaign(brand, 3, 1000, false);
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());

        assertThat(optimizeCalls()).isEmpty();
        assertThat(campaignCreators(brand, id, null)).hasSize(3);
    }

    @Test
    void theOptimizerPicksTheTeamWithinTheBudgetAndTheChoiceIsLogged() throws Exception {
        // le meilleur score d'abord prendrait les 3 premiers ; l'optimiseur factice prend les moins chers
        List<UUID> pool = pool(300, 280, 260, 50, 60, 70);
        Account brand = registerBrand("Optimized team");
        String id = createCampaign(brand, 3, 400, false);
        enableAi(true);
        stubScoreOk();
        stubViewsOk();
        stubOptimizeOk();
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());

        Set<String> cheapest = Set.of(pool.get(3).toString(), pool.get(4).toString(), pool.get(5).toString());
        assertThat(creatorsOf(brand, id)).isEqualTo(cheapest);
        JsonNode request = jsonBody(optimizeCalls().get(0));
        assertThat(request.get("count").asInt()).isEqualTo(3);
        assertThat(request.get("budget").asDouble()).isEqualTo(400.0);
        assertThat(request.get("candidates")).hasSize(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'OPTIMIZE' AND source = 'AI'",
                Long.class, UUID.fromString(id))).isEqualTo(1L);
    }

    @Test
    void anOptimizerAnswerThatBreaksTheBudgetIsIgnored() throws Exception {
        List<UUID> pool = pool(100, 100, 100, 100);
        Account brand = registerBrand("Cheating optimizer");
        String id = createCampaign(brand, 3, 1000, false);
        enableAi(true);
        stubScoreOk();
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        // budget 1000 mais le « service » propose 4 créateurs alors que 3 sont demandés
        stubOptimizeBody("{\"selected\":[\"" + pool.get(0) + "\",\"" + pool.get(1) + "\",\"" + pool.get(2) + "\",\"" + pool.get(3)
                + "\"],\"totalPrice\":400.0,\"totalReach\":1,\"totalScore\":1.0,\"reachMet\":true,\"status\":\"OPTIMAL\"}");

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());

        assertThat(campaignCreators(brand, id, null)).hasSize(3); // repli : les 3 meilleurs scores
    }

    @Test
    void anOptimizerThatSelectsAnUnknownCreatorOrFailsFallsBackToTheBestScores() throws Exception {
        pool(100, 100, 100, 100);
        Account brand = registerBrand("Unknown pick");
        String first = createCampaign(brand, 3, 1000, false);
        enableAi(true);
        stubScoreOk();
        postJson("/api/v1/ugc/campaigns/" + first + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        stubOptimizeBody("{\"selected\":[\"" + UUID.randomUUID() + "\"],\"totalPrice\":100.0,\"totalReach\":1,\"totalScore\":1.0,\"reachMet\":true,\"status\":\"OPTIMAL\"}");
        postJson("/api/v1/ugc/campaigns/" + first + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(campaignCreators(brand, first, null)).hasSize(3);

        String second = createCampaign(brand, 3, 1000, false);
        postJson("/api/v1/ugc/campaigns/" + second + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        stubOptimizeStatus(503);
        postJson("/api/v1/ugc/campaigns/" + second + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(campaignCreators(brand, second, null)).hasSize(3);
    }
}
