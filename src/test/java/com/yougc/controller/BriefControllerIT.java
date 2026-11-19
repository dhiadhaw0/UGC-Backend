package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BriefControllerIT extends AbstractApiTest {

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** Id d'un type de production par son nom, lu depuis l'API. */
    private String typeId(Account who, String name) throws Exception {
        for (JsonNode t : body(getJson("/api/v1/production-types", who.accessToken()))) {
            if (t.get("name").asText().equals(name)) {
                return t.get("id").asText();
            }
        }
        throw new IllegalStateException("production type not found: " + name);
    }

    /** Brief complet et valide pour « Portrait / Headshot » (BUILD, STANDARD, minimum 350 €). */
    private Map<String, Object> validPortraitBrief(Account who) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("productionTypeId", typeId(who, "Portrait / Headshot"));
        m.put("objective", "Nouvelles photos pour le site vitrine");
        m.put("style", "Lumineux, naturel");
        m.put("location", "Paris");
        m.put("timelineStart", today().plusDays(10).toString());
        m.put("timelineEnd", today().plusDays(20).toString());
        m.put("budgetTier", "STANDARD");
        m.put("budgetAmount", 500);
        m.put("bookingMode", "BUILD");
        return m;
    }

    private String createDraft(Account brand, Map<String, Object> body) throws Exception {
        return body(postJson("/api/v1/briefs", brand.accessToken(), body).andExpect(status().isCreated())).get("id").asText();
    }

    // ---- brouillon et sauvegarde par étape ----

    @Test
    void emptyDraftCanBeCreatedThenFilledStepByStep() throws Exception {
        Account brand = registerBrand("Acme");

        String id = body(postJson("/api/v1/briefs", brand.accessToken(), Map.of())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.currency").value("EUR"))).get("id").asText();

        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("objective", "Lancer la collection"))
                .andExpect(status().isOk());
        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("style", "Minimaliste", "location", "Lyon"))
                .andExpect(status().isOk());
        // les champs non fournis sont conservés
        getJson("/api/v1/briefs/" + id, brand.accessToken())
                .andExpect(jsonPath("$.objective").value("Lancer la collection"))
                .andExpect(jsonPath("$.style").value("Minimaliste"))
                .andExpect(jsonPath("$.location").value("Lyon"))
                .andExpect(jsonPath("$.status").value("DRAFT"));
        // une étape peut en remplacer une autre
        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("objective", "Nouvel objectif"))
                .andExpect(jsonPath("$.objective").value("Nouvel objectif"))
                .andExpect(jsonPath("$.style").value("Minimaliste"));
    }

    @Test
    void draftAnswersAreValidatedForConsistencyOnEverySave() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createDraft(brand, Map.of());

        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of(
                "timelineStart", today().plusDays(10).toString(), "timelineEnd", today().plusDays(5).toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BRIEF_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("timelineEnd"))
                .andExpect(jsonPath("$.errors[0].code").value("DATES_INCONSISTENT"));
        // l'étape invalide n'a pas été enregistrée
        getJson("/api/v1/briefs/" + id, brand.accessToken()).andExpect(jsonPath("$.timelineStart").doesNotExist());
    }

    @Test
    void unknownProductionTypeIsRejected() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/briefs", brand.accessToken(), Map.of("productionTypeId", UUID.randomUUID().toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("UNKNOWN_PRODUCTION_TYPE"));
    }

    @Test
    void bookingModeMustBeAllowedForTheProductionType() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/briefs", brand.accessToken(), Map.of(
                "productionTypeId", typeId(brand, "Campaign Production"), "bookingMode", "BUILD"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("bookingMode"))
                .andExpect(jsonPath("$.errors[0].code").value("BOOKING_MODE_NOT_ALLOWED"));
        postJson("/api/v1/briefs", brand.accessToken(), Map.of(
                "productionTypeId", typeId(brand, "Campaign Production"), "bookingMode", "SUGGEST"))
                .andExpect(status().isCreated());
    }

    @Test
    void campaignSizeOnlyAppliesToCampaignTypes() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/briefs", brand.accessToken(), Map.of(
                "productionTypeId", typeId(brand, "Social Reel"), "campaignSize", "M"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("CAMPAIGN_SIZE_NOT_APPLICABLE"));
    }

    @Test
    void fieldFormatsAreValidated() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/briefs", brand.accessToken(), Map.of("budgetAmount", -10)).andExpect(status().isBadRequest());
        postJson("/api/v1/briefs", brand.accessToken(), Map.of("budgetAmount", 0)).andExpect(status().isBadRequest());
        postJson("/api/v1/briefs", brand.accessToken(), Map.of("budgetTier", "LUXURY")).andExpect(status().isBadRequest());
        postJson("/api/v1/briefs", brand.accessToken(), Map.of("timelineStart", "not-a-date")).andExpect(status().isBadRequest());
        postJson("/api/v1/briefs", brand.accessToken(), Map.of("objective", "x".repeat(2001))).andExpect(status().isBadRequest());
    }

    // ---- soumission ----

    @Test
    void completeValidBriefIsSubmitted() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createDraft(brand, validPortraitBrief(brand));

        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        getJson("/api/v1/briefs/" + id, brand.accessToken()).andExpect(jsonPath("$.status").value("SUBMITTED"));
    }

    @Test
    void submittingAnIncompleteBriefListsEveryMissingField() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createDraft(brand, Map.of("objective", "Seulement l'objectif"));

        String response = postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BRIEF_INVALID"))
                .andReturn().getResponse().getContentAsString();

        for (String field : new String[]{"productionTypeId", "style", "location", "timelineStart", "timelineEnd",
                "budgetTier", "budgetAmount", "bookingMode"}) {
            assertThat(response).contains("\"field\":\"" + field + "\"");
        }
        assertThat(response).doesNotContain("\"field\":\"objective\"");
        getJson("/api/v1/briefs/" + id, brand.accessToken()).andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void budgetMustCoverTheMinimumCostOfTheRequiredRoles() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, Object> brief = validPortraitBrief(brand);
        brief.put("budgetAmount", 300); // minimum STANDARD pour 1 photographe : 350
        String id = createDraft(brand, brief);

        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("budgetAmount"))
                .andExpect(jsonPath("$.errors[0].code").value("BUDGET_TOO_LOW"))
                .andExpect(jsonPath("$.errors[0].message").value(containsString("350.00")));

        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("budgetAmount", 350)).andExpect(status().isOk());
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());
    }

    @Test
    void minimumBudgetGrowsWithTheTierAndTheTeam() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, Object> lookbook = validPortraitBrief(brand);
        lookbook.put("productionTypeId", typeId(brand, "Fashion Lookbook")); // 350 + 2×200 + 150 + 200 = 1100 (STANDARD)
        lookbook.put("budgetAmount", 1099);
        String id = createDraft(brand, lookbook);
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].message").value(containsString("1100.00")));

        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("budgetAmount", 1100)).andExpect(status().isOk());
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());

        // même équipe au palier PREMIUM : 700 + 2×500 + 300 + 400 = 2400
        lookbook.put("budgetTier", "PREMIUM");
        lookbook.put("budgetAmount", 1100);
        String premium = createDraft(brand, lookbook);
        postJson("/api/v1/briefs/" + premium + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].message").value(containsString("2400.00")));
    }

    @Test
    void timelineCannotStartInThePast() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, Object> brief = validPortraitBrief(brand);
        brief.put("timelineStart", today().minusDays(1).toString());
        brief.put("timelineEnd", today().plusDays(3).toString());
        String id = createDraft(brand, brief); // un brouillon peut contenir une date passée...

        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null) // ... mais pas être soumis
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("timelineStart"))
                .andExpect(jsonPath("$.errors[0].code").value("DATE_IN_PAST"));
    }

    @Test
    void dateInThePastIsEvaluatedWithTheInjectedClock() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createDraft(brand, validPortraitBrief(brand)); // commence dans 10 jours

        clock.advance(Duration.ofDays(15)); // le début est maintenant passé

        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("DATE_IN_PAST"));
    }

    @Test
    void campaignBriefNeedsASizeAndABudgetWithinItsRange() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, Object> campaign = validPortraitBrief(brand);
        campaign.put("productionTypeId", typeId(brand, "Campaign Production"));
        campaign.put("bookingMode", "SUGGEST");
        campaign.put("budgetAmount", 2000);
        String id = createDraft(brand, campaign);

        // taille manquante
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("campaignSize"));

        // S : 1 000–2 500 €
        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("campaignSize", "S", "budgetAmount", 900))
                .andExpect(status().isOk());
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("BUDGET_TOO_LOW"));
        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("budgetAmount", 3000)).andExpect(status().isOk());
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("BUDGET_TOO_HIGH"));
        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("budgetAmount", 2500)).andExpect(status().isOk());
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());
    }

    @Test
    void largeCampaignsHaveNoBudgetCeiling() throws Exception {
        Account brand = registerBrand("Acme");
        Map<String, Object> campaign = validPortraitBrief(brand);
        campaign.put("productionTypeId", typeId(brand, "Multi-channel Campaign"));
        campaign.put("bookingMode", "CURATED");
        campaign.put("campaignSize", "L");
        campaign.put("budgetAmount", 60000); // « 10 000–25 000 € et plus »
        String id = createDraft(brand, campaign);

        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());
    }

    // ---- machine à états ----

    @Test
    void submittedBriefIsFrozen() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createDraft(brand, validPortraitBrief(brand));
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());

        putJson("/api/v1/briefs/" + id, brand.accessToken(), Map.of("objective", "Trop tard"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRIEF_NOT_EDITABLE"));
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"))
                .andExpect(jsonPath("$.from").value("SUBMITTED"))
                .andExpect(jsonPath("$.to").value("SUBMITTED"));
    }

    // ---- propriété et accès ----

    @Test
    void aBrandCannotSeeOrChangeAnotherBrandsBrief() throws Exception {
        Account owner = registerBrand("Owner");
        Account other = registerBrand("Other");
        String id = createDraft(owner, validPortraitBrief(owner));

        getJson("/api/v1/briefs/" + id, other.accessToken()).andExpect(status().isNotFound());
        putJson("/api/v1/briefs/" + id, other.accessToken(), Map.of("objective", "Hacked")).andExpect(status().isNotFound());
        postJson("/api/v1/briefs/" + id + "/submit", other.accessToken(), null).andExpect(status().isNotFound());

        getJson("/api/v1/briefs/" + id, owner.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.objective").value("Nouvelles photos pour le site vitrine"))
                .andExpect(jsonPath("$.status").value("DRAFT"));
        getJson("/api/v1/briefs/" + UUID.randomUUID(), owner.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void onlyBrandsCanUseBriefEndpoints() throws Exception {
        Account creator = registerCreator("Not A Brand", "MODEL");
        Account admin = adminAccount();

        postJson("/api/v1/briefs", creator.accessToken(), Map.of()).andExpect(status().isForbidden());
        getJson("/api/v1/briefs", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/briefs", admin.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/briefs", null, Map.of()).andExpect(status().isUnauthorized());
    }

    @Test
    void listIsScopedToTheBrandFilterableByStatusAndPaginated() throws Exception {
        Account brand = registerBrand("Lister");
        Account other = registerBrand("Someone Else");
        createDraft(other, Map.of("objective", "pas à moi"));
        String d1 = createDraft(brand, Map.of("objective", "un"));
        createDraft(brand, Map.of("objective", "deux"));
        createDraft(brand, validPortraitBrief(brand));
        postJson("/api/v1/briefs/" + d1 + "/submit", brand.accessToken(), null).andExpect(status().isUnprocessableEntity());
        String submitted = createDraft(brand, validPortraitBrief(brand));
        postJson("/api/v1/briefs/" + submitted + "/submit", brand.accessToken(), null).andExpect(status().isOk());

        JsonNode all = body(getJson("/api/v1/briefs?size=2&page=0", brand.accessToken()).andExpect(status().isOk()));
        assertThat(all.get("totalElements").asInt()).isEqualTo(4);
        assertThat(all.get("content")).hasSize(2);
        assertThat(all.get("totalPages").asInt()).isEqualTo(2);

        getJson("/api/v1/briefs?status=SUBMITTED", brand.accessToken())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(submitted));
        getJson("/api/v1/briefs?status=DRAFT", brand.accessToken()).andExpect(jsonPath("$.totalElements").value(3));
        getJson("/api/v1/briefs?sort=brandId", brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/briefs?status=NOPE", brand.accessToken()).andExpect(status().isBadRequest());
    }
}
