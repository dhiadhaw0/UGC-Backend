package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.extension.ResponseTransformerV2;
import com.github.tomakehurst.wiremock.http.Response;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

/**
 * Faux service IA : répond à {@code POST /v1/score} en notant chaque créateur reçu d'un score déterministe tiré de son
 * identifiant (voir {@link #scoreOf}). Le test connaît donc l'ordre attendu sans connaître à l'avance les lots demandés.
 */
public class AiScoreTransformer implements ResponseTransformerV2 {

    public static final String NAME = "ai-score-echo";
    public static final String MODEL_VERSION = "fake-model-2026-11-19";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public boolean applyGlobally() {
        return false;
    }

    /** Score arbitraire mais stable de l'identifiant, dans [0, 1] et sans lien avec la formule de repli. */
    public static double scoreOf(String creatorId) {
        return (Math.abs(creatorId.hashCode()) % 9000) / 10_000.0 + 0.05;
    }

    @Override
    public Response transform(Response response, ServeEvent serveEvent) {
        try {
            JsonNode request = MAPPER.readTree(serveEvent.getRequest().getBodyAsString());
            ObjectNode body = MAPPER.createObjectNode().put("modelVersion", MODEL_VERSION);
            ArrayNode scores = body.putArray("scores");
            for (JsonNode creator : request.path("creators")) {
                ObjectNode s = scores.addObject();
                s.put("id", creator.path("id").asText());
                s.put("score", scoreOf(creator.path("id").asText()));
                ObjectNode components = s.putObject("components");
                for (String c : new String[]{"category", "style", "audience", "performance", "reliability", "history"}) {
                    components.put(c, 0.5);
                }
            }
            return Response.Builder.like(response).but().status(200)
                    .headers(response.getHeaders().plus(new com.github.tomakehurst.wiremock.http.HttpHeader("Content-Type", "application/json")))
                    .body(MAPPER.writeValueAsString(body)).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
