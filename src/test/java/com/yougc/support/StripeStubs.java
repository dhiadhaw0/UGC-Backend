package com.yougc.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

/**
 * Faux Stripe (WireMock) : un stub générique dont la réponse est fabriquée par {@link StripeResponseTransformer}
 * (identifiants aléatoires, montants repris de la requête). Un test peut le remplacer pour un endpoint avec
 * {@code wm.stubFor(...atPriority(1)...)}.
 */
public final class StripeStubs {

    private StripeStubs() {
    }

    public static void install(WireMockServer wm) {
        wm.stubFor(any(urlPathMatching("/v1/.*")).atPriority(10)
                .willReturn(aResponse().withTransformers(StripeResponseTransformer.NAME)));
    }

    // ------------------------------------------------------------------ lecture des appels reçus

    public static List<LoggedRequest> calls(WireMockServer wm, String path) {
        return wm.findAll(postRequestedFor(urlPathEqualTo(path)));
    }

    public static int count(WireMockServer wm, String path) {
        return calls(wm, path).size();
    }

    /** Champs d'un corps {@code application/x-www-form-urlencoded}. */
    public static Map<String, String> form(LoggedRequest request) {
        Map<String, String> out = new HashMap<>();
        for (String pair : request.getBodyAsString().split("&")) {
            String[] kv = pair.split("=", 2);
            out.put(java.net.URLDecoder.decode(kv[0], java.nio.charset.StandardCharsets.UTF_8),
                    kv.length > 1 ? java.net.URLDecoder.decode(kv[1], java.nio.charset.StandardCharsets.UTF_8) : "");
        }
        return out;
    }
}
