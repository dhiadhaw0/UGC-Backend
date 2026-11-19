package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profil UGC, assistant de création, brief, shortlist et offres en masse. */
class UgcCampaignIT extends AbstractUgcTest {

    // ------------------------------------------------------------------ profil UGC

    @Test
    void creatorBuildsAUgcProfileAndTheTierIsDerivedFromViews() throws Exception {
        Account creator = registerCreator("Lea UGC", "UGC_CREATOR");
        JsonNode taxonomy = body(getJson("/api/v1/ugc/taxonomy", creator.accessToken()).andExpect(status().isOk()));
        String beauty = null;
        String toneFun = null;
        for (JsonNode c : taxonomy.get("categories")) {
            if (c.get("name").asText().equals("Beauty")) {
                beauty = c.get("id").asText();
            }
        }
        for (JsonNode t : taxonomy.get("tags")) {
            if (t.get("type").asText().equals("TONE") && t.get("value").asText().equals("Fun")) {
                toneFun = t.get("id").asText();
            }
        }
        assertThat(beauty).isNotNull();
        getJson("/api/v1/creators/me/ugc-profile", creator.accessToken()).andExpect(status().isNotFound());

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("handle", "@lea.ugc");
        profile.put("platform", "TIKTOK");
        profile.put("avgViews", 50_000);
        profile.put("engagementRate", "0.065");
        profile.put("postingFrequency", 4);
        profile.put("audienceGeo", Map.of("FR", 0.6, "BE", 0.2));
        profile.put("pricePerVideo", "180.00");
        profile.put("categoryIds", List.of(beauty));
        profile.put("tagIds", List.of(toneFun));
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), profile).andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("MICRO"))
                .andExpect(jsonPath("$.reliabilityScore").value(100.0))
                .andExpect(jsonPath("$.categories[0].name").value("Beauty"))
                .andExpect(jsonPath("$.tags[0].value").value("Fun"))
                .andExpect(jsonPath("$.acceptsPaid").value(true));
        assertThat(jdbc.queryForObject("SELECT tier FROM creators WHERE user_id = ?", String.class, creator.userId())).isEqualTo("MICRO");

        profile.put("avgViews", 2_000_000);
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), profile).andExpect(jsonPath("$.tier").value("CELEB"));
        getJson("/api/v1/creators/me/ugc-profile", creator.accessToken()).andExpect(jsonPath("$.handle").value("@lea.ugc"));
    }

    @Test
    void ugcProfileInputIsValidatedAndScoresCannotBeSet() throws Exception {
        Account creator = registerCreator("Strict UGC", "UGC_CREATOR");
        Map<String, Object> ok = new LinkedHashMap<>(Map.of("handle", "@x", "platform", "INSTAGRAM", "avgViews", 1000,
                "engagementRate", "0.05", "pricePerVideo", "50"));
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), ok).andExpect(status().isOk());

        Map<String, Object> badRate = new LinkedHashMap<>(ok);
        badRate.put("engagementRate", "2");
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), badRate).andExpect(status().isBadRequest());
        Map<String, Object> badGeo = new LinkedHashMap<>(ok);
        badGeo.put("audienceGeo", Map.of("FR", 0.8, "BE", 0.7));
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), badGeo).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_AUDIENCE"));
        Map<String, Object> badCountry = new LinkedHashMap<>(ok);
        badCountry.put("audienceGeo", Map.of("france", 0.5));
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), badCountry).andExpect(status().isBadRequest());
        Map<String, Object> badCategory = new LinkedHashMap<>(ok);
        badCategory.put("categoryIds", List.of(UUID.randomUUID().toString()));
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), badCategory).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_CATEGORY"));
        Map<String, Object> negativePrice = new LinkedHashMap<>(ok);
        negativePrice.put("pricePerVideo", "-1");
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), negativePrice).andExpect(status().isBadRequest());

        // les scores envoyés par le créateur sont ignorés : ils appartiennent à la plateforme
        Map<String, Object> cheat = new LinkedHashMap<>(ok);
        cheat.put("reliabilityScore", 0);
        cheat.put("performanceScore", 100);
        putJson("/api/v1/creators/me/ugc-profile", creator.accessToken(), cheat).andExpect(status().isOk())
                .andExpect(jsonPath("$.reliabilityScore").value(100.0)).andExpect(jsonPath("$.performanceScore").value(50.0));

        // seul un créateur a un profil UGC
        putJson("/api/v1/creators/me/ugc-profile", registerBrand("NoUgc").accessToken(), ok).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/ugc-profile", null).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ assistant

    @Test
    void estimateCompletesTheMissingQuantitiesFromDefaultsThenFromThePool() throws Exception {
        Account brand = registerBrand("Estimator");
        // vivier vide : valeurs par défaut des paramètres (150 € la vidéo, 20 000 vues)
        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of("expectedCreators", 10)).andExpect(status().isOk())
                .andExpect(jsonPath("$.budgetTotal").value(1500.0)).andExpect(jsonPath("$.estimatedReach").value(200_000))
                .andExpect(jsonPath("$.basedOnCreatorPool").value(false));
        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of("budgetTotal", 1000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expectedCreators").value(6));

        ugcCreators(5, 100, 10_000);
        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of("targetReach", 100_000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expectedCreators").value(10)).andExpect(jsonPath("$.budgetTotal").value(1000.0))
                .andExpect(jsonPath("$.avgPricePerVideo").value(100.0)).andExpect(jsonPath("$.avgViewsPerVideo").value(10_000))
                .andExpect(jsonPath("$.basedOnCreatorPool").value(true));

        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of()).andExpect(status().isBadRequest());
        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of("expectedCreators", 2)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CREATORS_OUT_OF_RANGE"));
        postJson("/api/v1/ugc/campaigns/estimate", brand.accessToken(), Map.of("expectedCreators", 121)).andExpect(status().isUnprocessableEntity());
        postJson("/api/v1/ugc/campaigns/estimate", registerCreator("Nope", "UGC_CREATOR").accessToken(), Map.of("expectedCreators", 10))
                .andExpect(status().isForbidden());
    }

    @Test
    void creatingACampaignFillsTheComputedFieldsAndStartsInSetup() throws Exception {
        Account brand = registerBrand("Creator of campaigns");
        Map<String, Object> body = campaignBody(10, 1800, false);
        body.remove("budgetTotal");
        JsonNode c = body(postJson("/api/v1/ugc/campaigns", brand.accessToken(), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETUP")));
        assertThat(c.get("budgetTotal").decimalValue()).isEqualByComparingTo("1500.00"); // 10 × 150 € par défaut
        assertThat(c.get("targetReach").asLong()).isEqualTo(200_000);
        assertThat(c.get("platforms").get(0).asText()).isEqualTo("TIKTOK");
        assertThat(c.get("shipsProduct").asBoolean()).isFalse();

        // seul le reach est fourni : objectif PRODUCT_SEEDING => envoi de produit par défaut
        Map<String, Object> seeding = new LinkedHashMap<>(campaignBody(10, 1800, false));
        seeding.remove("budgetTotal");
        seeding.remove("expectedCreators");
        seeding.remove("shipsProduct");
        seeding.put("objective", "PRODUCT_SEEDING");
        seeding.put("targetReach", 300_000);
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), seeding).andExpect(status().isCreated())
                .andExpect(jsonPath("$.expectedCreators").value(15)).andExpect(jsonPath("$.shipsProduct").value(true));

        JsonNode history = body(getJson("/api/v1/ugc/campaigns/" + c.get("id").asText() + "/history", brand.accessToken()).andExpect(status().isOk()));
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("to").asText()).isEqualTo("SETUP");
    }

    @Test
    void campaignInputIsValidated() throws Exception {
        Account brand = registerBrand("Validator");
        Map<String, Object> noName = campaignBody(10, 1800, false);
        noName.put("name", " ");
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), noName).andExpect(status().isBadRequest());
        Map<String, Object> badDates = campaignBody(10, 1800, false);
        badDates.put("startDate", LocalDate.now().plusDays(10).toString());
        badDates.put("endDate", LocalDate.now().plusDays(5).toString());
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), badDates).andExpect(status().isBadRequest());
        Map<String, Object> badCountry = campaignBody(10, 1800, false);
        badCountry.put("targetCountries", List.of("FRANCE"));
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), badCountry).andExpect(status().isBadRequest());
        Map<String, Object> noQuantity = campaignBody(10, 1800, false);
        noQuantity.remove("budgetTotal");
        noQuantity.remove("expectedCreators");
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), noQuantity).andExpect(status().isBadRequest());
        Map<String, Object> tooFew = campaignBody(2, 300, false);
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), tooFew).andExpect(status().isUnprocessableEntity());
        Map<String, Object> tooMany = campaignBody(121, 20_000, false);
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), tooMany).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("CREATORS_OUT_OF_RANGE"));
        postJson("/api/v1/ugc/campaigns", registerCreator("Not a brand", "UGC_CREATOR").accessToken(), campaignBody(10, 1800, false))
                .andExpect(status().isForbidden());
        postJson("/api/v1/ugc/campaigns", null, campaignBody(10, 1800, false)).andExpect(status().isUnauthorized());
    }

    @Test
    void accessIsLimitedToTheOwningBrandAndAdmins() throws Exception {
        Account brand = registerBrand("Owner");
        Account other = registerBrand("Other");
        Account admin = adminAccount();
        String id = createCampaign(brand, 10, 1800, false);

        getJson("/api/v1/ugc/campaigns/" + id, other.accessToken()).andExpect(status().isNotFound());
        putJson("/api/v1/ugc/campaigns/" + id, other.accessToken(), campaignBody(10, 1800, false)).andExpect(status().isNotFound());
        postJson("/api/v1/ugc/campaigns/" + id + "/cancel", other.accessToken(), null).andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaigns/" + id + "/dashboard", other.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaigns/" + id, registerCreator("Snoop", "UGC_CREATOR").accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/ugc/campaigns/" + id, admin.accessToken()).andExpect(status().isOk());

        getJson("/api/v1/ugc/campaigns?size=100", brand.accessToken()).andExpect(jsonPath("$.content.length()").value(1));
        getJson("/api/v1/ugc/campaigns?size=100", other.accessToken()).andExpect(jsonPath("$.content.length()").value(0));
        getJson("/api/v1/ugc/campaigns?status=SETUP&size=100", admin.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/ugc/campaigns?sort=brandId,asc", brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/ugc/campaigns", registerCreator("Snoop2", "UGC_CREATOR").accessToken()).andExpect(status().isForbidden());
    }

    @Test
    void theAssistantAnswersAreEditableOnlyInSetup() throws Exception {
        ugcCreators(5, 100, 20_000);
        Account brand = registerBrand("Editor");
        String id = createCampaign(brand, 3, 400, false);
        Map<String, Object> changed = campaignBody(4, 600, false);
        changed.put("name", "Nouveau nom");
        putJson("/api/v1/ugc/campaigns/" + id, brand.accessToken(), changed).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nouveau nom")).andExpect(jsonPath("$.expectedCreators").value(4));

        matchCampaign(brand, id);
        putJson("/api/v1/ugc/campaigns/" + id, brand.accessToken(), changed).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_EDITABLE"));
    }

    // ------------------------------------------------------------------ brief

    @Test
    void theBriefIsGeneratedEditedAndLockedOnceOffersAreOut() throws Exception {
        ugcCreators(4, 100, 20_000);
        Account brand = registerBrand("Briefer");
        String id = createCampaign(brand, 3, 400, true);

        getJson("/api/v1/ugc/campaigns/" + id + "/brief", brand.accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRIEF_REQUIRED"));

        JsonNode brief = body(postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersion").value("template-v1")).andExpect(jsonPath("$.generatedBy").value("MANUAL")));
        assertThat(brief.get("text").asText()).contains("Lancement été").contains("Beauty").contains("Sérum hydratant");
        assertThat(brief.get("guidelines").asText()).contains("réception du produit"); // la campagne expédie un produit
        assertThat(brief.get("deliverables").get(0).get("format").asText()).isEqualTo("video");

        putJson("/api/v1/ugc/campaigns/" + id + "/brief", brand.accessToken(), Map.of("text", "Mon brief à moi", "guidelines", "Soyez naturels"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Mon brief à moi"))
                .andExpect(jsonPath("$.generatedBy").value("MANUAL"));
        putJson("/api/v1/ugc/campaigns/" + id + "/brief", brand.accessToken(), Map.of("text", " ")).andExpect(status().isBadRequest());
        putJson("/api/v1/ugc/campaigns/" + id + "/brief", registerBrand("Intruder").accessToken(), Map.of("text", "x")).andExpect(status().isNotFound());

        sendAllOffers(brand, id);
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRIEF_LOCKED"));
        putJson("/api/v1/ugc/campaigns/" + id + "/brief", brand.accessToken(), Map.of("text", "trop tard")).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ shortlist

    @Test
    void theShortlistIsRankedByBrandFit() throws Exception {
        UUID matching = ugcCreator(100, 20_000); // catégorie Beauty + ton Fun : le meilleur
        categorize(matching, "Beauty");
        tag(matching, "TONE", "Fun");
        UUID neutral = ugcCreator(100, 20_000); // aucune information : valeur neutre
        UUID wrongCategory = ugcCreator(100, 20_000); // catégorie sans rapport avec le produit
        categorize(wrongCategory, "Food");
        Account brand = registerBrand("Ranker");
        String id = createCampaign(brand, 3, 400, false);

        JsonNode shortlist = body(getJson("/api/v1/ugc/campaigns/" + id + "/shortlist", brand.accessToken()).andExpect(status().isOk()));
        List<String> order = new ArrayList<>();
        shortlist.get("entries").forEach(e -> order.add(e.get("creatorId").asText()));
        assertThat(order).containsExactly(matching.toString(), neutral.toString(), wrongCategory.toString());
        double first = shortlist.get("entries").get(0).get("brandFitScore").asDouble();
        double last = shortlist.get("entries").get(2).get("brandFitScore").asDouble();
        assertThat(first).isGreaterThan(last).isBetween(0.0, 1.0);
        assertThat(shortlist.get("totalPriceOfTop").decimalValue()).isEqualByComparingTo("300");
        getJson("/api/v1/ugc/campaigns/" + id + "/shortlist?limit=2", brand.accessToken()).andExpect(jsonPath("$.entries.length()").value(2));
    }

    @Test
    void onlyEligibleCreatorsAreShortlisted() throws Exception {
        UUID good = ugcCreator(100, 20_000);
        UUID unverified = ugcCreator(100, 20_000, "TIKTOK", false);
        UUID wrongPlatform = ugcCreator(100, 20_000, "YOUTUBE", true);
        UUID noPayout = ugcCreator(100, 20_000);
        testData.removePayoutAccount(noPayout);
        UUID busy = ugcCreator(100, 20_000);
        LocalDate start = LocalDate.now().plusDays(10);
        testData.block(busy, start, start.plusDays(5));
        UUID gifted = ugcCreator(100, 20_000);
        jdbc.update("UPDATE ugc_creator_profiles SET accepts_paid = FALSE WHERE creator_id = ?", gifted);

        Account brand = registerBrand("Picky");
        Map<String, Object> body = campaignBody(3, 400, false);
        body.put("startDate", start.toString());
        body.put("endDate", start.plusDays(14).toString());
        String id = body(postJson("/api/v1/ugc/campaigns", brand.accessToken(), body).andExpect(status().isCreated())).get("id").asText();

        JsonNode shortlist = body(getJson("/api/v1/ugc/campaigns/" + id + "/shortlist", brand.accessToken()).andExpect(status().isOk()));
        List<String> ids = new ArrayList<>();
        shortlist.get("entries").forEach(e -> ids.add(e.get("creatorId").asText()));
        assertThat(ids).containsExactly(good.toString());
        assertThat(ids).doesNotContain(unverified.toString(), wrongPlatform.toString(), noPayout.toString(), busy.toString(), gifted.toString());
    }

    @Test
    void confirmingTheShortlistAutomaticallyKeepsTheBestAndMovesToMatching() throws Exception {
        List<UUID> pool = ugcCreators(6, 100, 20_000);
        Account brand = registerBrand("Auto");
        String id = createCampaign(brand, 4, 500, false);

        JsonNode confirmed = body(postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk()));
        assertThat(confirmed).hasSize(4);
        confirmed.forEach(c -> {
            assertThat(c.get("status").asText()).isEqualTo("PENDING");
            assertThat(c.has("offeredAt")).isFalse(); // rien n'est envoyé à la confirmation
            assertThat(c.get("price").decimalValue()).isEqualByComparingTo("100");
            assertThat(pool).contains(UUID.fromString(c.get("creatorId").asText()));
        });
        assertThat(campaignStatus(id)).isEqualTo("MATCHING");
        JsonNode history = body(getJson("/api/v1/ugc/campaigns/" + id + "/history", brand.accessToken()));
        assertThat(history.get(history.size() - 1).get("to").asText()).isEqualTo("MATCHING");

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHORTLIST_ALREADY_COMPLETE"));
        // les créateurs déjà engagés ne sont plus reproposés
        getJson("/api/v1/ugc/campaigns/" + id + "/shortlist", brand.accessToken()).andExpect(jsonPath("$.entries.length()").value(2));
    }

    @Test
    void aManualShortlistIsCheckedAgainstEligibilityCountBudgetAndDuplicates() throws Exception {
        List<UUID> pool = ugcCreators(5, 150, 20_000);
        UUID unverified = ugcCreator(150, 20_000, "TIKTOK", false);
        Account brand = registerBrand("Manual");
        String id = createCampaign(brand, 3, 450, false);

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), Map.of("creatorIds", List.of(unverified.toString(), pool.get(0).toString())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SHORTLIST_INVALID"))
                .andExpect(jsonPath("$.errors[0].code").value("CREATOR_NOT_ELIGIBLE"));
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), Map.of("creatorIds", List.of(pool.get(0).toString(), pool.get(0).toString())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_CREATOR"));
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), Map.of("creatorIds", List.of(pool.get(0).toString(), pool.get(1).toString())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREATORS_OUT_OF_RANGE"));
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(),
                Map.of("creatorIds", List.of(pool.get(0).toString(), pool.get(1).toString(), pool.get(2).toString(), pool.get(3).toString())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BUDGET_EXCEEDED"));
        assertThat(campaignStatus(id)).isEqualTo("SETUP"); // aucun effet de bord après les refus

        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(),
                Map.of("creatorIds", List.of(pool.get(2).toString(), pool.get(3).toString(), pool.get(4).toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        assertThat(campaignStatus(id)).isEqualTo("MATCHING");
    }

    // ------------------------------------------------------------------ offres en masse

    @Test
    void offersAreQueuedThenSentAtFiftyPerMinute() throws Exception {
        List<UUID> pool = ugcCreators(60, 100, 20_000);
        Account brand = registerBrand("Bulk");
        String id = createCampaign(brand, 60, 7200, false);
        matchCampaign(brand, id);

        JsonNode queued = body(postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), null).andExpect(status().isOk()));
        assertThat(queued.get("queued").asInt()).isEqualTo(60);
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.queued").value(0)).andExpect(jsonPath("$.alreadyQueuedOrSent").value(60));
        // mise en file seulement : aucune offre n'est encore visible des créateurs
        assertThat(dashboard(brand, id).get("offersQueued").asLong()).isEqualTo(60);
        getJson("/api/v1/ugc/offers", accountOfCreator(pool.get(0)).accessToken()).andExpect(jsonPath("$.content.length()").value(0));

        assertThat(offerService.dispatchQueued()).isEqualTo(50);
        assertThat(offerService.dispatchQueued()).isZero(); // la minute en cours est épuisée
        clock.advance(Duration.ofSeconds(59));
        assertThat(offerService.dispatchQueued()).isZero();
        clock.advance(Duration.ofSeconds(2));
        assertThat(offerService.dispatchQueued()).isEqualTo(10);
        assertThat(offerService.dispatchQueued()).isZero();

        JsonNode d = dashboard(brand, id);
        assertThat(d.get("offersSent").asLong()).isEqualTo(60);
        assertThat(d.get("offersQueued").asLong()).isZero();
        // un créateur voit son offre avec le brief, son prix et son échéance
        Account first = accountOfCreator(pool.get(0));
        JsonNode offers = body(getJson("/api/v1/ugc/offers", first.accessToken()).andExpect(status().isOk()));
        assertThat(offers.get("content")).hasSize(1);
        JsonNode offer = offers.get("content").get(0);
        assertThat(offer.get("campaignName").asText()).isEqualTo("Lancement été");
        assertThat(offer.get("brandName").asText()).isEqualTo("Bulk");
        assertThat(offer.get("price").decimalValue()).isEqualByComparingTo("100");
        assertThat(offer.get("briefText").asText()).contains("Lancement été");
        assertThat(offer.has("offerExpiresAt")).isTrue();
        assertThat(countOf(notificationTypes(first), "UGC_OFFER")).isEqualTo(1);
    }

    @Test
    void queueingRequiresMatchingAndKnownCreators() throws Exception {
        ugcCreators(4, 100, 20_000);
        Account brand = registerBrand("Queue");
        String id = createCampaign(brand, 3, 400, false);
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_MATCHING")); // encore en SETUP
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), Map.of("campaignCreatorIds", List.of(UUID.randomUUID().toString())))
                .andExpect(status().isNotFound());

        // une liste restreint la mise en file à ces créateurs
        JsonNode creators = body(getJson("/api/v1/ugc/campaigns/" + id + "/creators", brand.accessToken()).andExpect(status().isOk()));
        String one = creators.get("content").get(0).get("id").asText();
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", brand.accessToken(), Map.of("campaignCreatorIds", List.of(one)))
                .andExpect(jsonPath("$.queued").value(1));
        assertThat(dashboard(brand, id).get("offersQueued").asLong()).isEqualTo(1);
        postJson("/api/v1/ugc/campaigns/" + id + "/offers", registerBrand("Thief").accessToken(), null).andExpect(status().isNotFound());
    }

    @Test
    void theDashboardSummarisesTheCampaign() throws Exception {
        ugcCreators(3, 200, 30_000);
        Account brand = registerBrand("Dash");
        String id = createCampaign(brand, 3, 720, false);
        matchCampaign(brand, id);
        JsonNode d = dashboard(brand, id);
        assertThat(d.get("status").asText()).isEqualTo("MATCHING");
        assertThat(d.get("creatorsByStatus").get("PENDING").asLong()).isEqualTo(3);
        assertThat(d.get("committedAmount").decimalValue()).isEqualByComparingTo("600");
        assertThat(d.get("estimatedReach").asLong()).isEqualTo(90_000);
        assertThat(d.get("progressPercent").asInt()).isZero();
        assertThat(new BigDecimal(d.get("budgetTotal").asText())).isEqualByComparingTo("720");
    }
}
