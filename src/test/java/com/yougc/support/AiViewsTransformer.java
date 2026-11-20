package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.extension.ResponseTransformerV2;
import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.http.Response;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

/**
 * Faux service IA : répond à {@code POST /v1/predict/views/batch} avec des vues égales à {@link #FACTOR} fois les vues
 * moyennes de chaque créateur reçu (volontairement différentes de la formule de repli, pour distinguer les deux sources).
 */
public class AiViewsTransformer implements ResponseTransformerV2 {

    public static final String NAME = "ai-views-factor";
    public static final String MODEL_VERSION = "fake-views-2026-11-20";
    public static final long FACTOR = 3;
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
            ObjectNode body = MAPPER.createObjectNode().put("modelVersion", MODEL_VERSION);
            ArrayNode views = body.putArray("views");
            for (JsonNode creator : request.path("creators")) {
                long v = creator.path("avgViews").asLong() * FACTOR;
                views.addObject().put("id", creator.path("id").asText()).put("views", v).put("low", v * 3 / 4).put("high", v * 5 / 4);
            }
            return Response.Builder.like(response).but().status(200)
                    .headers(response.getHeaders().plus(new HttpHeader("Content-Type", "application/json")))
                    .body(MAPPER.writeValueAsString(body)).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
