package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractAiTest;
import com.yougc.support.AiScoreTransformer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Scoring des créateurs par le service IA : appel par lots, cache Redis, journal, repli sur la formule Java. */
class AiScoringIT extends AbstractAiTest {

    private record Setup(Account brand, String campaignId, List<UUID> pool) {
    }

    /** Un vivier de créateurs et une campagne en SETUP (la shortlist peut être lue sans rien confirmer). */
    private Setup campaignWithPool(int creators) throws Exception {
        List<UUID> pool = new ArrayList<>();
        for (int i = 0; i < creators; i++) {
            UUID id = ugcCreator(100 + i, 20_000);
            if (i % 3 == 0) {
                categorize(id, "Beauty");
            }
            pool.add(id);
        }
        Account brand = registerBrand("AI Brand");
        return new Setup(brand, createCampaign(brand, 3, 3000, false), pool);
    }

    private List<String> expectedOrderByAi(List<UUID> pool) {
        return pool.stream().map(UUID::toString)
                .sorted(Comparator.comparingDouble((String id) -> AiScoreTransformer.scoreOf(id)).reversed()).toList();
    }

    // ------------------------------------------------------------------ IA désactivée

    @Test
    void withTheFlagOffNoCallIsMadeAndTheFormulaRanks() throws Exception {
        Setup s = campaignWithPool(6);
        stubScoreOk();
        JsonNode shortlist = shortlist(s.brand(), s.campaignId());

        assertThat(shortlist.get("scoredBy").asText()).isEqualTo("RULES");
        assertThat(shortlist.get("modelVersion").asText()).isEqualTo("formula-v1");
        assertThat(scoreCalls()).isEmpty();
        assertThat(logCount(s.campaignId(), "AI") + logCount(s.campaignId(), "RULES")).isZero(); // rien à tracer sans appel
        // Beauty (1 créateur sur 3) passe devant : la formule récompense la catégorie
        assertThat(shortlist.get("entries").get(0).get("brandFitScore").asDouble())
                .isGreaterThan(shortlist.get("entries").get(shortlist.get("entries").size() - 1).get("brandFitScore").asDouble());
    }

    // ------------------------------------------------------------------ IA activée

    @Test
    void withTheFlagOnTheAiServiceRanksAndTheCallIsTraced() throws Exception {
        Setup s = campaignWithPool(6);
        enableAi(true);
        stubScoreOk();

        JsonNode shortlist = shortlist(s.brand(), s.campaignId());
        assertThat(shortlist.get("scoredBy").asText()).isEqualTo("AI");
        assertThat(shortlist.get("modelVersion").asText()).isEqualTo(AiScoreTransformer.MODEL_VERSION);
        assertThat(creatorOrder(shortlist)).isEqualTo(expectedOrderByAi(s.pool()));
        for (JsonNode e : shortlist.get("entries")) {
            assertThat(e.get("brandFitScore").asDouble()).isBetween(0.0, 1.0);
        }

        // un seul appel, avec le jeton partagé, sans aucune donnée d'identité
        assertThat(scoreCalls()).hasSize(1);
        var call = scoreCalls().get(0);
        assertThat(call.getHeader("Authorization")).isEqualTo("Bearer test-ai-token");
        JsonNode sent = jsonBody(call);
        assertThat(sent.get("context").get("kind").asText()).isEqualTo("UGC_CAMPAIGN");
        assertThat(sent.get("context").get("category").asText()).isEqualTo("beauty");
        assertThat(sent.get("context").get("tone").asText()).isEqualTo("fun");
        assertThat(sent.get("creators")).hasSize(6);
        Set<String> sentIds = new HashSet<>();
        sent.get("creators").forEach(c -> sentIds.add(c.get("id").asText()));
        assertThat(sentIds).containsExactlyInAnyOrderElementsOf(s.pool().stream().map(UUID::toString).toList());
        assertThat(sent.toString()).doesNotContain("Fixture").doesNotContain("@fx").doesNotContain("displayName").doesNotContain("handle");
        assertThat(sent.get("creators").get(0).has("pricePerVideo")).isTrue();

        // une ligne de journal par créateur noté, avec ses features, son score et la version du modèle
        assertThat(logCount(s.campaignId(), "AI")).isEqualTo(6);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM ai_prediction_logs WHERE campaign_id = ? AND creator_id = ?",
                UUID.fromString(s.campaignId()), s.pool().get(0));
        assertThat(row.get("model_version")).isEqualTo(AiScoreTransformer.MODEL_VERSION);
        assertThat(row.get("features").toString()).contains("engagementRate").contains("beauty");
        assertThat(((Number) row.get("score")).doubleValue()).isEqualTo(AiScoreTransformer.scoreOf(s.pool().get(0).toString()), org.assertj.core.data.Offset.offset(0.0001));
        assertThat((Integer) row.get("latency_ms")).isNotNull();
    }

    @Test
    void scoresAreCachedInRedisAndANewCampaignStateChangesTheKey() throws Exception {
        Setup s = campaignWithPool(4);
        enableAi(true);
        stubScoreOk();

        shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(1);
        assertThat(cachedKeys(s.campaignId())).isEqualTo(4);
        assertThat(redis.getExpire(redis.keys("brandfit:" + s.campaignId() + ":*").iterator().next())).isBetween(3000L, 3600L); // 1 h

        JsonNode again = shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(1); // servi par le cache
        assertThat(again.get("scoredBy").asText()).isEqualTo("AI");
        assertThat(logCount(s.campaignId(), "AI")).isEqualTo(4); // le cache n'ajoute pas de ligne de journal

        // la marque change le ton de la campagne : l'empreinte change, les anciens scores ne sont plus servis
        Map<String, Object> changed = campaignBody(3, 3000, false);
        changed.put("tone", "Luxury");
        putJson("/api/v1/ugc/campaigns/" + s.campaignId(), s.brand().accessToken(), changed).andExpect(status().isOk());
        shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(2);
        assertThat(cachedKeys(s.campaignId())).isEqualTo(8); // anciens (expirent seuls) et nouveaux
    }

    @Test
    void aChangedCreatorProfileIsScoredAgain() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        stubScoreOk();
        shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(1);

        jdbc.update("UPDATE ugc_creator_profiles SET engagement_rate = 0.09 WHERE creator_id = ?", s.pool().get(0));
        shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(2);
        assertThat(jsonBody(scoreCalls().get(1)).get("creators")).hasSize(1); // seul le créateur modifié est redemandé
    }

    @Test
    void creatorsAreScoredByBatchesOf200() throws Exception {
        Setup s = campaignWithPool(201);
        enableAi(true);
        stubScoreOk();
        JsonNode shortlist = shortlist(s.brand(), s.campaignId());

        assertThat(scoreCalls()).hasSize(2);
        assertThat(jsonBody(scoreCalls().get(0)).get("creators")).hasSize(200);
        assertThat(jsonBody(scoreCalls().get(1)).get("creators")).hasSize(1);
        assertThat(shortlist.get("entries")).hasSize(200); // la liste renvoyée est plafonnée à 200 entrées
        assertThat(shortlist.get("scoredBy").asText()).isEqualTo("AI");
        assertThat(creatorOrder(shortlist)).isEqualTo(expectedOrderByAi(s.pool()).subList(0, 200));
    }

    @Test
    void theAdminCanSwitchTheAiOnAtRuntime() throws Exception {
        Setup s = campaignWithPool(3);
        stubScoreOk();
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("RULES");

        putJson("/api/v1/admin/settings/ai_enabled", adminAccount().accessToken(), Map.of("value", "true")).andExpect(status().isOk());
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("AI");
        putJson("/api/v1/admin/settings/ai_enabled", adminAccount().accessToken(), Map.of("value", "false")).andExpect(status().isOk());
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("RULES");
        putJson("/api/v1/admin/settings/ai_enabled", s.brand().accessToken(), Map.of("value", "true")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ pannes : repli sur la formule

    private void assertFallback(Setup s, int expectedAttempts) throws Exception {
        JsonNode shortlist = shortlist(s.brand(), s.campaignId());
        assertThat(shortlist.get("scoredBy").asText()).isEqualTo("RULES");
        assertThat(shortlist.get("modelVersion").asText()).isEqualTo("formula-v1");
        assertThat(shortlist.get("entries")).hasSize(s.pool().size()); // l'utilisateur ne voit aucune erreur
        shortlist.get("entries").forEach(e -> assertThat(e.get("brandFitScore").asDouble()).isBetween(0.0, 1.0));
        assertThat(scoreCalls()).hasSize(expectedAttempts);
        assertThat(logCount(s.campaignId(), "RULES")).isEqualTo(s.pool().size());
        assertThat(cachedKeys(s.campaignId())).isZero(); // un repli n'est jamais mis en cache
    }

    @Test
    void aServerErrorIsRetriedOnceThenTheFormulaTakesOver() throws Exception {
        Setup s = campaignWithPool(4);
        enableAi(true);
        stubScoreStatus(500);
        assertFallback(s, 2); // 2 essais
    }

    @Test
    void aSlowServiceTimesOutAndTheFormulaTakesOver() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        stubScoreDelay(4000); // délai maximal de test : 1,5 s
        long started = System.currentTimeMillis();
        assertFallback(s, 2);
        assertThat(System.currentTimeMillis() - started).isLessThan(9_000); // 2 × 1,5 s, jamais 2 × 4 s
    }

    @Test
    void aDroppedConnectionFallsBack() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        stubScoreFault();
        assertFallback(s, 2);
    }

    @Test
    void aRejectionIsNotRetriedAndDoesNotCountAsAnOutage() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        stubScoreStatus(401); // jeton refusé : inutile de réessayer
        assertFallback(s, 1);
        assertThat(breakers.circuitBreaker("ai-score").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void anInconsistentAnswerIsTreatedAsAnOutage() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        String missing = "{\"modelVersion\":\"x\",\"scores\":[{\"id\":\"" + s.pool().get(0) + "\",\"score\":0.5,\"components\":"
                + "{\"category\":0.5,\"style\":0.5,\"audience\":0.5,\"performance\":0.5,\"reliability\":0.5,\"history\":0.5}}]}";
        stubScoreBody(missing); // 2 créateurs sur 3 manquent
        assertFallback(s, 2);
    }

    @Test
    void outOfRangeScoresAndUnknownIdsAreRejected() throws Exception {
        Setup s = campaignWithPool(2);
        enableAi(true);
        String comps = "\"components\":{\"category\":0.5,\"style\":0.5,\"audience\":0.5,\"performance\":0.5,\"reliability\":0.5,\"history\":0.5}";
        stubScoreBody("{\"modelVersion\":\"x\",\"scores\":[{\"id\":\"" + s.pool().get(0) + "\",\"score\":1.7," + comps + "},{\"id\":\""
                + s.pool().get(1) + "\",\"score\":0.5," + comps + "}]}");
        assertFallback(s, 2);

        WIREMOCK.resetRequests();
        stubScoreBody("{\"modelVersion\":\"x\",\"scores\":[{\"id\":\"" + UUID.randomUUID() + "\",\"score\":0.5," + comps + "},{\"id\":\""
                + s.pool().get(1) + "\",\"score\":0.5," + comps + "}]}");
        shortlist(s.brand(), s.campaignId());
        assertThat(scoreCalls()).hasSize(2);
        stubScoreBody("not json");
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("RULES");
    }

    @Test
    void theCircuitOpensAfterRepeatedFailuresAndStopsCallingTheService() throws Exception {
        Setup s = campaignWithPool(3);
        enableAi(true);
        stubScoreStatus(503);

        for (int i = 0; i < 4; i++) {
            assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("RULES");
        }
        // 5 appels échoués suffisent à ouvrir le circuit (fenêtre de 10, seuil 50 %) : les suivants ne partent plus
        assertThat(scoreCalls()).hasSize(5);
        assertThat(breakers.circuitBreaker("ai-score").getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // le service revient : tant que le circuit est ouvert, on reste sur la formule, sans attendre de délai
        stubScoreOk();
        long started = System.currentTimeMillis();
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("RULES");
        assertThat(scoreCalls()).hasSize(5);
        assertThat(System.currentTimeMillis() - started).isLessThan(3_000);

        // le circuit se referme (ici : forcé) et l'IA reprend la main
        breakers.circuitBreaker("ai-score").transitionToHalfOpenState();
        assertThat(shortlist(s.brand(), s.campaignId()).get("scoredBy").asText()).isEqualTo("AI");
    }

    @Test
    void aFallbackStillLetsTheCampaignMoveForward() throws Exception {
        Setup s = campaignWithPool(5);
        enableAi(true);
        stubScoreStatus(500);
        postJson("/api/v1/ugc/campaigns/" + s.campaignId() + "/brief/generate", s.brand().accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + s.campaignId() + "/shortlist/confirm", s.brand().accessToken(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        assertThat(campaignStatus(s.campaignId())).isEqualTo("MATCHING");
    }

    @Test
    void theEstimatedViewsComeFromTheViewsFormula() throws Exception {
        UUID matching = ugcCreator(100, 20_000);
        categorize(matching, "Beauty"); // × 1,1
        UUID mismatch = ugcCreator(100, 20_000);
        categorize(mismatch, "Food"); // × 0,9
        UUID unreliable = ugcCreator(100, 20_000);
        jdbc.update("UPDATE ugc_creator_profiles SET reliability_score = 60 WHERE creator_id = ?", unreliable); // × 0,6
        Account brand = registerBrand("Views Brand");
        String id = createCampaign(brand, 3, 400, false);

        JsonNode shortlist = shortlist(brand, id);
        Map<String, Long> views = new java.util.HashMap<>();
        shortlist.get("entries").forEach(e -> views.put(e.get("creatorId").asText(), e.get("estimatedViews").asLong()));
        assertThat(views.get(matching.toString())).isEqualTo(22_000);
        assertThat(views.get(mismatch.toString())).isEqualTo(18_000);
        assertThat(views.get(unreliable.toString())).isEqualTo(12_000);

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT estimated_views FROM campaign_creators WHERE creator_id = ? AND campaign_id = ?", Long.class,
                matching, UUID.fromString(id))).isEqualTo(22_000);
    }
}
