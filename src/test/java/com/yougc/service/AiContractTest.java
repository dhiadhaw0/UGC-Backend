package com.yougc.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.yougc.dto.AiDtos.BriefRequest;
import com.yougc.dto.AiDtos.BriefResponse;
import com.yougc.dto.AiDtos.CreatorScore;
import com.yougc.dto.AiDtos.ScoreRequest;
import com.yougc.dto.AiDtos.ScoreResponse;
import com.yougc.dto.AiDtos.OptimizeRequest;
import com.yougc.dto.AiDtos.OptimizeResponse;
import com.yougc.dto.AiDtos.ViewsBatchRequest;
import com.yougc.dto.AiDtos.ViewsBatchResponse;
import com.yougc.dto.AiDtos.ViewsRequest;
import com.yougc.dto.AiDtos.ViewsResponse;
import com.yougc.util.BrandFitFormula;
import com.yougc.util.UgcBrandFit;
import com.yougc.util.ViewsPredictor;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Test de contrat Java/FastAPI : les fichiers de {@code contracts/} sont les mêmes que ceux des tests Python
 * ({@code ai-service/tests}). Le client Java sérialise exactement ce que le service attend, lit exactement ce qu'il
 * répond, et la formule de repli Java donne les mêmes scores que le service IA sans artefacts.
 */
class AiContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL) // comme la configuration de l'application
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static String fixture(String name) throws Exception {
        return Files.readString(Path.of("contracts", name));
    }

    private static JsonNode tree(String json) throws Exception {
        return MAPPER.readTree(json);
    }

    @Test
    void theJavaClientSerializesExactlyTheScoreRequestTheServiceExpects() throws Exception {
        ScoreRequest request = MAPPER.readValue(fixture("score-request.json"), ScoreRequest.class);
        assertThat(tree(MAPPER.writeValueAsString(request))).isEqualTo(tree(fixture("score-request.json")));
    }

    @Test
    void theJavaClientReadsTheScoreResponseTheServiceSends() throws Exception {
        ScoreResponse response = MAPPER.readValue(fixture("score-response.json"), ScoreResponse.class);
        assertThat(response.modelVersion()).isEqualTo("formula-v1");
        assertThat(response.scores()).hasSize(3);
        assertThat(tree(MAPPER.writeValueAsString(response))).isEqualTo(tree(fixture("score-response.json")));
    }

    @Test
    void theFallbackFormulaGivesTheSameScoresAsTheAiService() throws Exception {
        ScoreRequest request = MAPPER.readValue(fixture("score-request.json"), ScoreRequest.class);
        ScoreResponse expected = MAPPER.readValue(fixture("score-response.json"), ScoreResponse.class);
        for (int i = 0; i < request.creators().size(); i++) {
            BrandFitFormula.Result java = UgcBrandFit.score(request.context(), request.creators().get(i));
            CreatorScore python = expected.scores().get(i);
            assertThat(python.id()).isEqualTo(request.creators().get(i).id());
            assertThat(java.score()).isCloseTo(python.score(), within(1e-9));
            assertThat(java.components().category()).isCloseTo(python.components().category(), within(1e-9));
            assertThat(java.components().style()).isCloseTo(python.components().style(), within(1e-9));
            assertThat(java.components().audience()).isCloseTo(python.components().audience(), within(1e-9));
            assertThat(java.components().performance()).isCloseTo(python.components().performance(), within(1e-9));
            assertThat(java.components().reliability()).isCloseTo(python.components().reliability(), within(1e-9));
            assertThat(java.components().history()).isCloseTo(python.components().history(), within(1e-9));
        }
    }

    @Test
    void everyScoreOfTheFormulaIsWithinZeroAndOne() throws Exception {
        ScoreRequest request = MAPPER.readValue(fixture("score-request.json"), ScoreRequest.class);
        request.creators().forEach(c -> assertThat(UgcBrandFit.score(request.context(), c).score()).isBetween(0.0, 1.0));
    }

    @Test
    void theViewsFormulaMatchesTheAiService() throws Exception {
        ViewsRequest request = MAPPER.readValue(fixture("views-request.json"), ViewsRequest.class);
        ViewsResponse expected = MAPPER.readValue(fixture("views-response.json"), ViewsResponse.class);
        ViewsPredictor.Prediction p = ViewsPredictor.predict(request.context().category(), request.creator().categories(),
                request.creator().reliabilityScore(), request.creator().avgViews());
        assertThat(p.views()).isEqualTo(expected.views());
        assertThat(p.low()).isEqualTo(expected.low());
        assertThat(p.high()).isEqualTo(expected.high());
        assertThat(tree(MAPPER.writeValueAsString(request))).isEqualTo(tree(fixture("views-request.json")));
    }

    @Test
    void theViewsBatchContractRoundTripsAndMatchesTheLocalFormula() throws Exception {
        ViewsBatchRequest request = MAPPER.readValue(fixture("views-batch-request.json"), ViewsBatchRequest.class);
        ViewsBatchResponse expected = MAPPER.readValue(fixture("views-batch-response.json"), ViewsBatchResponse.class);
        assertThat(tree(MAPPER.writeValueAsString(request))).isEqualTo(tree(fixture("views-batch-request.json")));
        assertThat(tree(MAPPER.writeValueAsString(expected))).isEqualTo(tree(fixture("views-batch-response.json")));
        for (int i = 0; i < request.creators().size(); i++) {
            var creator = request.creators().get(i);
            ViewsPredictor.Prediction local = ViewsPredictor.predict(request.context().category(), creator.categories(),
                    creator.reliabilityScore(), creator.avgViews());
            assertThat(expected.views().get(i).id()).isEqualTo(creator.id());
            assertThat(local.views()).isEqualTo(expected.views().get(i).views());
            assertThat(local.low()).isEqualTo(expected.views().get(i).low());
            assertThat(local.high()).isEqualTo(expected.views().get(i).high());
        }
    }

    @Test
    void theOptimizeContractRoundTrips() throws Exception {
        OptimizeRequest request = MAPPER.readValue(fixture("optimize-request.json"), OptimizeRequest.class);
        OptimizeResponse response = MAPPER.readValue(fixture("optimize-response.json"), OptimizeResponse.class);
        assertThat(tree(MAPPER.writeValueAsString(request))).isEqualTo(tree(fixture("optimize-request.json")));
        assertThat(tree(MAPPER.writeValueAsString(response))).isEqualTo(tree(fixture("optimize-response.json")));
        assertThat(response.selected()).containsExactlyInAnyOrder("a", "b", "c");
        assertThat(response.status()).isEqualTo("OPTIMAL");
    }

    @Test
    void theBriefContractRoundTrips() throws Exception {
        BriefRequest request = MAPPER.readValue(fixture("brief-request.json"), BriefRequest.class);
        assertThat(tree(MAPPER.writeValueAsString(request))).isEqualTo(tree(fixture("brief-request.json")));
        BriefResponse response = MAPPER.readValue(fixture("brief-response.json"), BriefResponse.class);
        assertThat(response.deliverables().get(0).durationSeconds()).isEqualTo(30);
        assertThat(tree(MAPPER.writeValueAsString(response))).isEqualTo(tree(fixture("brief-response.json")));
    }

    @Test
    void viewsFollowCategoryAndReliability() {
        assertThat(ViewsPredictor.predict("beauty", List.of("beauty"), 100, 20_000).views()).isEqualTo(22_000);
        assertThat(ViewsPredictor.predict("beauty", List.of("food"), 100, 20_000).views()).isEqualTo(18_000);
        assertThat(ViewsPredictor.predict("beauty", List.of(), 100, 20_000).views()).isEqualTo(20_000);
        assertThat(ViewsPredictor.predict("Beauty ", List.of(" BEAUTY"), 100, 20_000).views()).isEqualTo(22_000);
        assertThat(ViewsPredictor.predict("beauty", List.of(), 60, 20_000).views()).isEqualTo(12_000);
        assertThat(ViewsPredictor.predict("beauty", List.of(), 0, 20_000).views()).isEqualTo(10_000); // plancher de l'indice
        assertThat(ViewsPredictor.predict("beauty", List.of(), 500, 20_000).views()).isEqualTo(20_000); // plafond de l'indice
        ViewsPredictor.Prediction p = ViewsPredictor.predict("beauty", null, 100, 1000);
        assertThat(p.low()).isLessThan(p.views()).isLessThan(p.high());
    }
}
