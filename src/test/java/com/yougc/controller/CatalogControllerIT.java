package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Le catalogue est chargé par Flyway au démarrage et exposé en lecture seule. */
class CatalogControllerIT extends AbstractApiTest {

    @Test
    void catalogueContainsTheFourteenProductionTypesFromTheSixCategories() throws Exception {
        Account brand = registerBrand("Acme");

        JsonNode types = body(getJson("/api/v1/production-types", brand.accessToken()).andExpect(status().isOk()));

        assertThat(types).hasSize(14);
        Set<String> categories = new HashSet<>();
        types.forEach(t -> categories.add(t.get("category").asText()));
        assertThat(categories).containsExactlyInAnyOrder("PHOTO_PRODUCTION", "VIDEO_PRODUCTION", "PODCAST_INTERVIEW",
                "UGC_CONTENT", "EVENT_COVERAGE", "CAMPAIGN_PRODUCTION");
        assertThat(types.findValuesAsText("name")).doesNotHaveDuplicates();
    }

    @Test
    void everyProductionTypeHasBookingModesAndAtLeastOneRequiredRole() throws Exception {
        Account brand = registerBrand("Acme");

        JsonNode types = body(getJson("/api/v1/production-types", brand.accessToken()));

        for (JsonNode t : types) {
            assertThat(t.get("bookingModes").size()).as(t.get("name").asText() + " modes").isGreaterThanOrEqualTo(2);
            boolean hasRequired = false;
            for (JsonNode r : t.get("defaultRoles")) {
                hasRequired |= r.get("required").asBoolean();
                assertThat(r.get("quantity").asInt()).isPositive();
            }
            assertThat(hasRequired).as(t.get("name").asText() + " has a required role").isTrue();
        }
    }

    @Test
    void campaignTypesCannotBeBookedInBuildMode() throws Exception {
        Account brand = registerBrand("Acme");

        JsonNode types = body(getJson("/api/v1/production-types?category=CAMPAIGN_PRODUCTION", brand.accessToken()));

        assertThat(types).hasSize(2);
        for (JsonNode t : types) {
            assertThat(t.get("campaign").asBoolean()).isTrue();
            assertThat(t.get("bookingModes").findValuesAsText("")).isEmpty();
            assertThat(t.get("bookingModes").toString()).doesNotContain("BUILD").contains("SUGGEST", "CURATED");
        }
        JsonNode photo = body(getJson("/api/v1/production-types?category=PHOTO_PRODUCTION", brand.accessToken()));
        assertThat(photo).hasSize(4);
        assertThat(photo.get(0).get("bookingModes").toString()).contains("BUILD", "SUGGEST", "CURATED");
    }

    @Test
    void productionTypeDetailAndNotFound() throws Exception {
        Account creator = registerCreator("Reader", "MODEL"); // tout utilisateur authentifié peut lire
        String id = body(getJson("/api/v1/production-types?category=VIDEO_PRODUCTION", creator.accessToken()))
                .get(0).get("id").asText();

        getJson("/api/v1/production-types/" + id, creator.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.category").value("VIDEO_PRODUCTION"));
        getJson("/api/v1/production-types/" + UUID.randomUUID(), creator.accessToken())
                .andExpect(status().isNotFound());
    }

    @Test
    void campaignSizesMatchTheSpecBudgets() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/campaign-sizes", brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].size").value("S"))
                .andExpect(jsonPath("$[0].minBudget").value(1000.0))
                .andExpect(jsonPath("$[0].maxBudget").value(2500.0))
                .andExpect(jsonPath("$[1].size").value("M"))
                .andExpect(jsonPath("$[1].minBudget").value(3500.0))
                .andExpect(jsonPath("$[1].maxBudget").value(8000.0))
                .andExpect(jsonPath("$[2].size").value("L"))
                .andExpect(jsonPath("$[2].minBudget").value(10000.0))
                .andExpect(jsonPath("$[2].maxBudget").value(25000.0))
                .andExpect(jsonPath("$[0].roles.length()").value(2))
                .andExpect(jsonPath("$[2].roles.length()").value(7));
    }

    @Test
    void rateRangesCoverEveryRoleAndTier() throws Exception {
        Account brand = registerBrand("Acme");

        JsonNode all = body(getJson("/api/v1/rate-ranges", brand.accessToken()).andExpect(status().isOk()));
        assertThat(all).hasSize(com.yougc.enums.CreativeRole.values().length * 3); // chaque métier × 3 paliers
        for (JsonNode r : all) {
            assertThat(r.get("maxRate").decimalValue()).isGreaterThanOrEqualTo(r.get("minRate").decimalValue());
        }

        getJson("/api/v1/rate-ranges?role=PHOTOGRAPHER", brand.accessToken())
                .andExpect(jsonPath("$.length()").value(3));
        getJson("/api/v1/rate-ranges?role=PHOTOGRAPHER&budgetTier=STANDARD", brand.accessToken())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].minRate").value(350.0))
                .andExpect(jsonPath("$[0].maxRate").value(700.0))
                .andExpect(jsonPath("$[0].currency").value("EUR"));
        getJson("/api/v1/rate-ranges?budgetTier=PREMIUM", brand.accessToken())
                .andExpect(jsonPath("$.length()").value(19));
    }

    @Test
    void rangesOfAdjacentTiersDoNotOverlapInTheMiddle() throws Exception {
        Account brand = registerBrand("Acme");
        JsonNode all = body(getJson("/api/v1/rate-ranges", brand.accessToken()));

        for (String role : new String[]{"PHOTOGRAPHER", "VIDEOGRAPHER", "MODEL", "MUA", "STYLIST", "DA", "AUDIO",
                "EDITOR", "PRODUCER", "UGC_CREATOR", "STUDIO", "MARKETING_STRATEGIST", "COMMUNITY_MANAGER",
                "COPYWRITER", "GRAPHIC_DESIGNER", "MOTION_DESIGNER", "SEO_SPECIALIST", "PAID_ADS", "PR_INFLUENCE"}) {
            double budgetMax = 0, standardMin = 0, standardMax = 0, premiumMin = 0;
            for (JsonNode r : all) {
                if (!r.get("role").asText().equals(role)) {
                    continue;
                }
                switch (r.get("budgetTier").asText()) {
                    case "BUDGET_FRIENDLY" -> budgetMax = r.get("maxRate").asDouble();
                    case "STANDARD" -> {
                        standardMin = r.get("minRate").asDouble();
                        standardMax = r.get("maxRate").asDouble();
                    }
                    default -> premiumMin = r.get("minRate").asDouble();
                }
            }
            assertThat(budgetMax).as(role + " budget→standard").isEqualTo(standardMin);
            assertThat(standardMax).as(role + " standard→premium").isEqualTo(premiumMin);
        }
    }

    @Test
    void catalogueRequiresAuthentication() throws Exception {
        getJson("/api/v1/production-types", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/campaign-sizes", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/rate-ranges", null).andExpect(status().isUnauthorized());
    }

    @Test
    void catalogueIsReadOnly() throws Exception {
        Account admin = adminAccount();

        postJson("/api/v1/production-types", admin.accessToken(), java.util.Map.of("name", "X"))
                .andExpect(status().is4xxClientError());
        deleteJson("/api/v1/production-types/" + UUID.randomUUID(), admin.accessToken())
                .andExpect(status().is4xxClientError());
    }
}
