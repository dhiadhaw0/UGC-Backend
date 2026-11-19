package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractAiTest;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Brief généré par le service IA (LLM) avec repli sur le modèle de texte. */
class AiBriefIT extends AbstractAiTest {

    private String campaign(Account brand) throws Exception {
        ugcCreators(3, 100, 20_000);
        return createCampaign(brand, 3, 400, true);
    }

    private JsonNode generate(Account brand, String id) throws Exception {
        return body(postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk()));
    }

    @Test
    void theAiBriefIsStoredWithItsModelVersion() throws Exception {
        Account brand = registerBrand("AI Briefer");
        String id = campaign(brand);
        enableAi(true);
        stubBrief(200, Files.readString(Path.of("contracts", "brief-response.json")));

        JsonNode brief = generate(brand, id);
        assertThat(brief.get("generatedBy").asText()).isEqualTo("AI");
        assertThat(brief.get("modelVersion").asText()).isEqualTo("claude-sonnet-5-5");
        assertThat(brief.get("text").asText()).isEqualTo("Présentez le sérum comme vous le feriez à une amie.");
        assertThat(brief.get("guidelines").asText()).contains("Filmez en vertical");
        assertThat(brief.get("deliverables").get(0).get("durationSeconds").asInt()).isEqualTo(30);
        assertThat(brief.get("deliverables").get(0).get("platform").asText()).isEqualTo("TIKTOK");

        // la requête envoyée décrit la campagne, avec le jeton partagé
        assertThat(briefCalls()).hasSize(1);
        JsonNode sent = jsonBody(briefCalls().get(0));
        assertThat(briefCalls().get(0).getHeader("Authorization")).isEqualTo("Bearer test-ai-token");
        assertThat(sent.get("productType").asText()).isEqualTo("Beauty");
        assertThat(sent.get("objective").asText()).isEqualTo("PRODUCT_SEEDING");
        assertThat(sent.get("language").asText()).isEqualTo("fr");
        assertThat(sent.get("countries").get(0).asText()).isEqualTo("FR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'BRIEF' AND source = 'AI'",
                Long.class, UUID.fromString(id))).isEqualTo(1);

        // la marque peut ensuite la réécrire
        putJson("/api/v1/ugc/campaigns/" + id + "/brief", brand.accessToken(), java.util.Map.of("text", "Version de la marque"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.generatedBy").value("MANUAL"));
    }

    @Test
    void whenTheServiceFailsTheTextTemplateTakesOver() throws Exception {
        Account brand = registerBrand("Fallback Briefer");
        String id = campaign(brand);
        enableAi(true);
        stubBrief(503, "{\"detail\":\"no LLM configured\"}");

        JsonNode brief = generate(brand, id);
        assertThat(brief.get("generatedBy").asText()).isEqualTo("MANUAL");
        assertThat(brief.get("modelVersion").asText()).isEqualTo("template-v1");
        assertThat(brief.get("text").asText()).contains("Lancement été");
        assertThat(briefCalls()).hasSize(2); // 2 essais
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'BRIEF' AND source = 'RULES'",
                Long.class, UUID.fromString(id))).isEqualTo(1);
    }

    @Test
    void anUnusableAiBriefIsNeverStored() throws Exception {
        Account brand = registerBrand("Careful Briefer");
        String id = campaign(brand);
        enableAi(true);
        stubBrief(200, "{\"text\":\"   \",\"guidelines\":\"\",\"tone\":\"Fun\",\"deliverables\":[],\"modelVersion\":\"x\"}");
        assertThat(generate(brand, id).get("generatedBy").asText()).isEqualTo("MANUAL");
        stubBrief(200, "{\"text\":\"ok\",\"guidelines\":\"\",\"tone\":\"Fun\",\"deliverables\":[]}"); // sans version de modèle
        assertThat(generate(brand, id).get("modelVersion").asText()).isEqualTo("template-v1");
    }

    @Test
    void toneAndDeliverablesFromTheAiAreSanitised() throws Exception {
        Account brand = registerBrand("Sanitiser");
        String id = campaign(brand);
        enableAi(true);
        stubBrief(200, "{\"text\":\"Brief\",\"guidelines\":\"G\",\"tone\":\"" + "x".repeat(80) + "\",\"deliverables\":["
                + "{\"format\":\"video\",\"count\":2,\"durationSeconds\":15,\"platform\":\"MYSPACE\"},"
                + "{\"format\":\"\",\"count\":1},{\"format\":\"photo\",\"count\":0}],\"modelVersion\":\"m\"}");
        JsonNode brief = generate(brand, id);
        assertThat(brief.get("tone").asText()).hasSize(50); // la colonne est limitée à 50 caractères
        assertThat(brief.get("deliverables")).hasSize(1); // les livrables invalides sont écartés
        assertThat(brief.get("deliverables").get(0).has("platform")).isFalse(); // plateforme inconnue ignorée
        assertThat(brief.get("deliverables").get(0).get("count").asInt()).isEqualTo(2);
    }

    @Test
    void withTheFlagOffTheTemplateIsUsedWithoutAnyCall() throws Exception {
        Account brand = registerBrand("Offline Briefer");
        String id = campaign(brand);
        stubBrief(200, Files.readString(Path.of("contracts", "brief-response.json")));
        assertThat(generate(brand, id).get("generatedBy").asText()).isEqualTo("MANUAL");
        assertThat(briefCalls()).isEmpty();
    }
}
