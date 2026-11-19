package com.yougc.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.extension.ResponseTransformerV2;
import com.github.tomakehurst.wiremock.http.Response;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Faux Stripe déterministe : fabrique la réponse JSON d'un endpoint Stripe à partir du formulaire reçu
 * (montants et destinations repris de la requête, identifiants aléatoires).
 */
public class StripeResponseTransformer implements ResponseTransformerV2 {

    public static final String NAME = "stripe-fake";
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
        var request = serveEvent.getRequest();
        String path = request.getUrl().split("\\?")[0];
        String[] seg = path.split("/"); // ["", "v1", "payment_intents", "pi_x", "cancel"]
        Map<String, String> form = form(request.getBodyAsString());
        boolean isGet = request.getMethod().getName().equals("GET");
        Map<String, Object> body = new LinkedHashMap<>();

        switch (seg[2]) {
            case "payment_intents" -> {
                body.put("object", "payment_intent");
                body.put("currency", form.getOrDefault("currency", "eur"));
                if (seg.length == 3) { // création
                    body.put("id", "pi_" + random());
                    body.put("amount", Long.parseLong(form.get("amount")));
                    body.put("status", "requires_payment_method");
                    body.put("client_secret", "cs_" + random());
                } else if (seg.length == 5 && seg[4].equals("cancel")) {
                    body.put("id", seg[3]);
                    body.put("amount", 0);
                    body.put("status", "canceled");
                } else { // lecture
                    body.put("id", seg[3]);
                    body.put("amount", 0);
                    body.put("status", "requires_payment_method");
                    body.put("client_secret", "cs_retrieved");
                }
            }
            case "transfers" -> {
                body.put("id", "tr_" + random());
                body.put("object", "transfer");
                body.put("amount", Long.parseLong(form.get("amount")));
                body.put("destination", form.get("destination"));
            }
            case "refunds" -> {
                body.put("id", "re_" + random());
                body.put("object", "refund");
                body.put("status", "succeeded");
                body.put("amount", Long.parseLong(form.get("amount")));
            }
            case "accounts" -> {
                body.put("object", "account");
                if (isGet) { // compte complet par défaut
                    body.put("id", seg[3]);
                    body.put("charges_enabled", true);
                    body.put("payouts_enabled", true);
                    body.put("details_submitted", true);
                } else {
                    body.put("id", "acct_" + random());
                    body.put("charges_enabled", false);
                    body.put("payouts_enabled", false);
                    body.put("details_submitted", false);
                }
            }
            case "account_links" -> {
                body.put("object", "account_link");
                body.put("url", "https://connect.stripe.com/setup/e/" + form.get("account") + "/onboarding");
                body.put("expires_at", 4102444800L);
            }
            default -> {
                return Response.Builder.like(response).but().status(404).body("{\"error\":{\"message\":\"unknown\"}}").build();
            }
        }
        try {
            return Response.Builder.like(response).but().status(200)
                    .headers(response.getHeaders().plus(new com.github.tomakehurst.wiremock.http.HttpHeader("Content-Type", "application/json")))
                    .body(MAPPER.writeValueAsString(body)).build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String random() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 14);
    }

    private static Map<String, String> form(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return out;
    }
}
