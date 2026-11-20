package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.extension.ResponseTransformerV2;
import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.http.Response;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Faux service IA : répond à {@code POST /v1/shortlist/optimize} en choisissant les candidats les MOINS CHERS qui tiennent
 * dans le budget (au plus {@code count}) : un ordre volontairement différent du « meilleur score d'abord » du repli.
 */
public class AiOptimizeTransformer implements ResponseTransformerV2 {

    public static final String NAME = "ai-optimize-cheapest";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public boolean applyGlobally() {
        return false;
    }

    @Override
    public Response transform(Response response, ServeEvent serveEvent) {
        try {
            JsonNode request = MAPPER.readTree(serveEvent.getRequest().getBodyAsString());
            List<JsonNode> candidates = new ArrayList<>();
            request.path("candidates").forEach(candidates::add);
            candidates.sort(Comparator.comparingDouble((JsonNode c) -> c.path("price").asDouble()).thenComparing(c -> c.path("id").asText()));
            double budget = request.path("budget").asDouble();
            int count = request.path("count").asInt();
            double total = 0;
            long reach = 0;
            double score = 0;
            ObjectNode body = MAPPER.createObjectNode();
            var selected = body.putArray("selected");
            for (JsonNode c : candidates) {
                if (selected.size() < count && total + c.path("price").asDouble() <= budget + 1e-9) {
                    selected.add(c.path("id").asText());
                    total += c.path("price").asDouble();
                    reach += c.path("estimatedViews").asLong();
                    score += c.path("score").asDouble();
                }
            }
            body.put("totalPrice", total).put("totalReach", reach).put("totalScore", score)
                    .put("reachMet", request.hasNonNull("targetReach") && reach >= request.path("targetReach").asLong())
                    .put("status", selected.size() == count ? "OPTIMAL" : "PARTIAL");
            return Response.Builder.like(response).but().status(200)
                    .headers(response.getHeaders().plus(new HttpHeader("Content-Type", "application/json")))
                    .body(MAPPER.writeValueAsString(body)).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
