package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accueil guidé : la checklist reflète l'état réel du compte et n'est jamais saisie. */
class OnboardingIT extends AbstractDeliveryTest {

    private static boolean done(JsonNode checklist, String step) {
        for (JsonNode s : checklist.get("steps")) {
            if (s.get("step").asText().equals(step)) {
                return s.get("done").asBoolean();
            }
        }
        throw new AssertionError("étape absente : " + step);
    }

    @Test
    void brandChecklistFollowsTheProfile() throws Exception {
        Account brand = registerBrand("Onboarding Marque");

        JsonNode before = body(getJson("/api/v1/onboarding", brand.accessToken()).andExpect(status().isOk()));
        assertThat(before.get("totalCount").asInt()).isEqualTo(3);
        assertThat(before.get("doneCount").asInt()).isZero();
        assertThat(before.get("complete").asBoolean()).isFalse();
        assertThat(done(before, "PROFILE")).isFalse();
        assertThat(done(before, "FIRST_PROJECT")).isFalse();
        assertThat(done(before, "FIRST_PAYMENT")).isFalse();

        Map<String, Object> profile = new HashMap<>();
        profile.put("companyName", "Onboarding Marque");
        profile.put("industry", "Mode");
        profile.put("description", "Une marque de vêtements.");
        putJson("/api/v1/brands/me", brand.accessToken(), profile).andExpect(status().isOk());

        JsonNode after = body(getJson("/api/v1/onboarding", brand.accessToken()));
        assertThat(done(after, "PROFILE")).isTrue();
        assertThat(after.get("doneCount").asInt()).isEqualTo(1);
    }

    @Test
    void creatorChecklistFollowsTheProfileAndOnlyCountsOwnData() throws Exception {
        Account creator = registerCreator("Onboarding Crea", "PHOTOGRAPHER");
        Account other = registerCreator("Onboarding Autre", "VIDEOGRAPHER");

        JsonNode before = body(getJson("/api/v1/onboarding", creator.accessToken()).andExpect(status().isOk()));
        assertThat(before.get("totalCount").asInt()).isEqualTo(5);
        assertThat(done(before, "PROFILE")).isFalse();
        assertThat(done(before, "PORTFOLIO")).isFalse();
        assertThat(done(before, "RATES")).isFalse();
        assertThat(done(before, "PAYOUT")).isFalse();
        assertThat(done(before, "VERIFIED")).isFalse();

        Map<String, Object> profile = new HashMap<>();
        profile.put("displayName", "Onboarding Crea");
        profile.put("username", "onboarding_" + System.nanoTime() % 100000);
        profile.put("bio", "Photographe de produits.");
        profile.put("primaryRole", "PHOTOGRAPHER");
        profile.put("location", "Tunis");
        profile.put("country", "TN");
        profile.put("rateMin", 100);
        profile.put("rateMax", 400);
        profile.put("currency", "EUR");
        profile.put("available", true);
        putJson("/api/v1/creators/me", creator.accessToken(), profile).andExpect(status().isOk());

        JsonNode after = body(getJson("/api/v1/onboarding", creator.accessToken()));
        assertThat(done(after, "PROFILE")).isTrue();
        assertThat(done(after, "RATES")).isTrue();
        assertThat(done(after, "PORTFOLIO")).isFalse();
        assertThat(after.get("doneCount").asInt()).isEqualTo(2);

        JsonNode untouched = body(getJson("/api/v1/onboarding", other.accessToken()));
        assertThat(untouched.get("doneCount").asInt()).isZero();
    }

    @Test
    void visitorsAndAdminsHaveNoChecklist() throws Exception {
        getJson("/api/v1/onboarding", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/onboarding", adminAccount().accessToken()).andExpect(status().isForbidden());
    }
}
