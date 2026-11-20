package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Aides pour les tests du service IA : faux service (WireMock), indicateur d'activation, circuit breaker remis à zéro. */
public abstract class AbstractAiTest extends AbstractUgcTest {

    @Autowired
    protected CircuitBreakerRegistry breakers;

    @Autowired
    protected StringRedisTemplate redis;

    @Autowired
    private ObjectMapper jsonMapper;

    @BeforeEach
    void aiOff() {
        enableAi(false);
        breakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset); // le registre est partagé entre les tests
    }

    @AfterEach
    void aiOffAgain() {
        enableAi(false);
        breakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    protected void enableAi(boolean enabled) {
        jdbc.update("UPDATE platform_settings SET value = ? WHERE key = 'ai_enabled'", String.valueOf(enabled));
    }

    // ------------------------------------------------------------------ faux service IA

    protected void stubScoreOk() {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/score")).atPriority(1)
                .willReturn(aResponse().withTransformers(AiScoreTransformer.NAME)));
    }

    protected void stubScoreStatus(int status) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/score")).atPriority(1).willReturn(aResponse().withStatus(status).withBody("{}")));
    }

    protected void stubScoreDelay(int millis) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/score")).atPriority(1)
                .willReturn(aResponse().withTransformers(AiScoreTransformer.NAME).withFixedDelay(millis)));
    }

    protected void stubScoreBody(String json) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/score")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(json)));
    }

    protected void stubScoreFault() {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/score")).atPriority(1).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    }

    protected void stubViewsOk() {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/predict/views/batch")).atPriority(1)
                .willReturn(aResponse().withTransformers(AiViewsTransformer.NAME)));
    }

    protected void stubViewsBody(String json) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/predict/views/batch")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(json)));
    }

    protected void stubViewsStatus(int status) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/predict/views/batch")).atPriority(1).willReturn(aResponse().withStatus(status).withBody("{}")));
    }

    protected void stubOptimizeOk() {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/shortlist/optimize")).atPriority(1)
                .willReturn(aResponse().withTransformers(AiOptimizeTransformer.NAME)));
    }

    protected void stubOptimizeBody(String json) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/shortlist/optimize")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(json)));
    }

    protected void stubOptimizeStatus(int status) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/shortlist/optimize")).atPriority(1).willReturn(aResponse().withStatus(status).withBody("{}")));
    }

    protected List<LoggedRequest> viewsCalls() {
        return StripeStubs.calls(WIREMOCK, "/v1/predict/views/batch");
    }

    protected List<LoggedRequest> optimizeCalls() {
        return StripeStubs.calls(WIREMOCK, "/v1/shortlist/optimize");
    }

    protected void stubBrief(int status, String json) {
        WIREMOCK.stubFor(post(urlPathEqualTo("/v1/brief/generate")).atPriority(1)
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(json)));
    }

    protected List<LoggedRequest> scoreCalls() {
        return StripeStubs.calls(WIREMOCK, "/v1/score");
    }

    protected List<LoggedRequest> briefCalls() {
        return StripeStubs.calls(WIREMOCK, "/v1/brief/generate");
    }

    protected JsonNode jsonBody(LoggedRequest request) throws Exception {
        return jsonMapper.readTree(request.getBodyAsString());
    }

    // ------------------------------------------------------------------ lecture

    protected JsonNode shortlist(Account brand, String campaignId) throws Exception {
        return body(getJson("/api/v1/ugc/campaigns/" + campaignId + "/shortlist?limit=500", brand.accessToken()).andExpect(status().isOk()));
    }

    protected List<String> creatorOrder(JsonNode shortlist) {
        List<String> ids = new ArrayList<>();
        shortlist.get("entries").forEach(e -> ids.add(e.get("creatorId").asText()));
        return ids;
    }

    protected long logCount(String campaignId, String source) {
        return jdbc.queryForObject("SELECT count(*) FROM ai_prediction_logs WHERE campaign_id = ? AND kind = 'SCORE' AND source = ?",
                Long.class, UUID.fromString(campaignId), source);
    }

    protected long cachedKeys(String campaignId) {
        var keys = redis.keys("brandfit:" + campaignId + ":*");
        return keys == null ? 0 : keys.size();
    }
}
