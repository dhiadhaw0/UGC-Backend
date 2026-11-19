package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Matching par règles (SUGGEST / BUILD / CURATED) et propositions de campagne, sur un jeu de 30 créateurs. */
class MatchingServiceIT extends AbstractApiTest {

    @Autowired
    JdbcTemplate jdbc;

    private final Set<UUID> excluded = new HashSet<>();

    @BeforeEach
    void cleanSlate() {
        testData.clearCreators();
        excluded.clear();
    }

    // ------------------------------------------------------------------ fixtures

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private String typeId(Account who, String name) throws Exception {
        for (JsonNode t : body(getJson("/api/v1/production-types", who.accessToken()))) {
            if (t.get("name").asText().equals(name)) {
                return t.get("id").asText();
            }
        }
        throw new IllegalStateException("production type not found: " + name);
    }

    private String createSubmittedBrief(Account brand, String type, String mode, String tier, int budget,
                                        String location, Map<String, Object> extra) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("productionTypeId", typeId(brand, type));
        m.put("objective", "Objectif");
        m.put("style", "Style");
        m.put("location", location);
        m.put("timelineStart", today().plusDays(10).toString());
        m.put("timelineEnd", today().plusDays(20).toString());
        m.put("budgetTier", tier);
        m.put("budgetAmount", budget);
        m.put("bookingMode", mode);
        m.putAll(extra);
        String id = body(postJson("/api/v1/briefs", brand.accessToken(), m).andExpect(status().isCreated())).get("id").asText();
        postJson("/api/v1/briefs/" + id + "/submit", brand.accessToken(), null).andExpect(status().isOk());
        return id;
    }

    private String briefStatus(Account brand, String id) throws Exception {
        return body(getJson("/api/v1/briefs/" + id, brand.accessToken())).get("status").asText();
    }

    private JsonNode teams(Account brand, String briefId) throws Exception {
        return body(getJson("/api/v1/briefs/" + briefId + "/suggested-teams", brand.accessToken()).andExpect(status().isOk()));
    }

    private JsonNode teamOfTier(JsonNode teams, String tier) {
        for (JsonNode t : teams) {
            if (tier.equals(t.path("budgetTier").asText())) {
                return t;
            }
        }
        return null;
    }

    private BigDecimal sumRates(JsonNode team) {
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode m : team.get("members")) {
            sum = sum.add(m.get("rate").decimalValue());
        }
        return sum;
    }

    private List<UUID> memberIds(JsonNode team) {
        List<UUID> ids = new ArrayList<>();
        team.get("members").forEach(m -> ids.add(UUID.fromString(m.get("creatorId").asText())));
        return ids;
    }

    /**
     * 30 créateurs pour « Fashion Lookbook » (1 photographe, 2 modèles, 1 MUA, 1 styliste) :
     * 27 éligibles (9 par palier) + 3 pièges très bien notés qui ne doivent JAMAIS être proposés
     * (indisponible, non vérifié, période bloquée).
     */
    private void seedThirtyCreators() {
        String paris = "Paris";
        // BUDGET_FRIENDLY
        testData.verified("PHOTOGRAPHER", "BUDGET_FRIENDLY", paris, 200, 4.0);
        testData.verified("PHOTOGRAPHER", "BUDGET_FRIENDLY", paris, 250, 4.5);
        testData.verified("MODEL", "BUDGET_FRIENDLY", paris, 100, 4.0);
        testData.verified("MODEL", "BUDGET_FRIENDLY", paris, 120, 4.2);
        testData.verified("MODEL", "BUDGET_FRIENDLY", paris, 140, 4.6);
        testData.verified("MUA", "BUDGET_FRIENDLY", paris, 90, 4.1);
        testData.verified("MUA", "BUDGET_FRIENDLY", paris, 110, 4.4);
        testData.verified("STYLIST", "BUDGET_FRIENDLY", paris, 120, 4.0);
        testData.verified("STYLIST", "BUDGET_FRIENDLY", paris, 140, 4.3);
        // STANDARD
        testData.verified("PHOTOGRAPHER", "STANDARD", paris, 400, 4.0);
        testData.verified("PHOTOGRAPHER", "STANDARD", paris, 450, 4.9);
        testData.verified("MODEL", "STANDARD", paris, 250, 4.0);
        testData.verified("MODEL", "STANDARD", paris, 280, 4.7);
        testData.verified("MODEL", "STANDARD", paris, 300, 4.8);
        testData.verified("MUA", "STANDARD", paris, 180, 4.2);
        testData.verified("MUA", "STANDARD", paris, 200, 4.6);
        testData.verified("STYLIST", "STANDARD", paris, 250, 4.1);
        testData.verified("STYLIST", "STANDARD", paris, 280, 4.5);
        // PREMIUM
        testData.verified("PHOTOGRAPHER", "PREMIUM", paris, 800, 4.2);
        testData.verified("PHOTOGRAPHER", "PREMIUM", paris, 900, 4.9);
        testData.verified("MODEL", "PREMIUM", paris, 600, 4.0);
        testData.verified("MODEL", "PREMIUM", paris, 650, 4.7);
        testData.verified("MODEL", "PREMIUM", paris, 700, 4.8);
        testData.verified("MUA", "PREMIUM", paris, 400, 4.3);
        testData.verified("MUA", "PREMIUM", paris, 450, 4.6);
        testData.verified("STYLIST", "PREMIUM", paris, 500, 4.1);
        testData.verified("STYLIST", "PREMIUM", paris, 550, 4.5);
        // pièges (note 5.0, tarif bas : ils gagneraient s'ils étaient éligibles)
        excluded.add(testData.creator("PHOTOGRAPHER", "STANDARD", paris, 300, 350, 5.0, 9, false, true)); // indisponible
        excluded.add(testData.creator("MODEL", "PREMIUM", paris, 100, 150, 5.0, 9, true, false));         // non vérifié
        UUID blocked = testData.creator("MUA", "STANDARD", paris, 100, 150, 5.0, 9, true, true);          // période bloquée
        testData.block(blocked, today().plusDays(12), today().plusDays(14));
        excluded.add(blocked);
    }

    // ------------------------------------------------------------------ SUGGEST

    @Test
    void submittingAFashionBriefGeneratesThreeTeamsOnePerTierWithinBudget() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 3000, "Paris", Map.of());

        assertThat(briefStatus(brand, id)).isEqualTo("MATCHED");
        JsonNode result = teams(brand, id);
        assertThat(result).hasSize(3);
        for (String tier : new String[]{"BUDGET_FRIENDLY", "STANDARD", "PREMIUM"}) {
            JsonNode team = teamOfTier(result, tier);
            assertThat(team).as("team for tier " + tier).isNotNull();
            assertThat(team.get("members")).hasSize(5); // 1 photographe + 2 modèles + 1 MUA + 1 styliste
            assertThat(team.get("status").asText()).isEqualTo("PENDING");
            assertThat(team.get("generatedBy").asText()).isEqualTo("RULES");
            assertThat(team.get("totalCost").decimalValue()).isEqualByComparingTo(sumRates(team));
            assertThat(team.get("totalCost").decimalValue()).isLessThanOrEqualTo(BigDecimal.valueOf(3000));
            assertThat(team.get("score").doubleValue()).isBetween(0.0, 1.0);
            assertThat(team.get("description").asText()).contains("PHOTOGRAPHER").contains("2× MODEL");
        }
    }

    @Test
    void teamsNeverContainUnavailableUnverifiedOrBlockedCreators() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 20_000, "Paris", Map.of());

        for (JsonNode team : teams(brand, id)) {
            for (UUID member : memberIds(team)) {
                assertThat(excluded).doesNotContain(member);
            }
        }
    }

    @Test
    void membersAreTheBestRatedEligibleCreatorsWhenBudgetIsNotAConstraint() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 20_000, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        assertThat(sumRates(teamOfTier(result, "BUDGET_FRIENDLY"))).isEqualByComparingTo("760"); // 250+140+120+110+140
        assertThat(sumRates(teamOfTier(result, "STANDARD"))).isEqualByComparingTo("1510");       // 450+300+280+200+280
        assertThat(sumRates(teamOfTier(result, "PREMIUM"))).isEqualByComparingTo("3250");        // 900+700+650+450+550
    }

    @Test
    void everyTierStaysWithinATightBudget() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 3000, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        BigDecimal premium = sumRates(teamOfTier(result, "PREMIUM"));
        assertThat(premium).isLessThanOrEqualTo(BigDecimal.valueOf(3000)).isGreaterThanOrEqualTo(BigDecimal.valueOf(2950));
        // les paliers moins chers gardent leurs meilleurs créateurs
        assertThat(sumRates(teamOfTier(result, "STANDARD"))).isEqualByComparingTo("1510");
    }

    @Test
    void tiersThatDoNotFitTheBudgetAreOmitted() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 1500, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        assertThat(result).hasSize(2); // PREMIUM coûte au moins 2 950 €
        assertThat(teamOfTier(result, "PREMIUM")).isNull();
        assertThat(sumRates(teamOfTier(result, "STANDARD"))).isLessThanOrEqualTo(BigDecimal.valueOf(1500));
    }

    @Test
    void nothingIsProposedWhenNoCompleteTeamFitsTheBudget() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();

        // le plus petit budget accepté pour ce type au palier BUDGET_FRIENDLY est 490 €, l'équipe la moins chère coûte 630 €
        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "BUDGET_FRIENDLY", 500, "Paris", Map.of());

        assertThat(teams(brand, id)).isEmpty();
        assertThat(briefStatus(brand, id)).isEqualTo("SUBMITTED");
    }

    @Test
    void edgeCaseARoleWithoutAnyAvailableCreatorYieldsNoProposal() throws Exception {
        Account brand = registerBrand("Acme");
        testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 400, 4.5); // pas un seul créateur AUDIO

        String id = createSubmittedBrief(brand, "Podcast Episode", "SUGGEST", "STANDARD", 600, "Paris", Map.of());

        assertThat(teams(brand, id)).isEmpty();
        assertThat(briefStatus(brand, id)).isEqualTo("SUBMITTED");

        // un créateur AUDIO apparaît : la prochaine consultation génère les équipes à la demande
        testData.verified("AUDIO", "STANDARD", "Paris", 300, 4.0);
        JsonNode later = teams(brand, id);
        assertThat(later).hasSize(1);
        assertThat(later.get(0).get("budgetTier").asText()).isEqualTo("STANDARD");
        assertThat(briefStatus(brand, id)).isEqualTo("MATCHED");
    }

    @Test
    void anUnavailableOrBlockedOnlyCandidateMeansNoProposalForThatRole() throws Exception {
        Account brand = registerBrand("Acme");
        testData.creator("AUDIO", "STANDARD", "Paris", 300, 350, 4.9, 5, false, true); // indisponible
        UUID blocked = testData.creator("AUDIO", "STANDARD", "Paris", 300, 350, 4.9, 5, true, true);
        testData.block(blocked, today().plusDays(15), today().plusDays(16)); // chevauche la timeline [+10, +20]
        UUID outside = testData.creator("AUDIO", "STANDARD", "Paris", 320, 350, 3.0, 5, true, true);
        testData.block(outside, today().plusDays(30), today().plusDays(35)); // bloqué APRÈS la timeline : éligible

        String id = createSubmittedBrief(brand, "Podcast Episode", "SUGGEST", "STANDARD", 600, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        assertThat(result).hasSize(1);
        assertThat(memberIds(result.get(0))).containsExactly(outside);
    }

    @Test
    void equalRatingsAreBrokenByProximityToTheBriefLocation() throws Exception {
        Account brand = registerBrand("Acme");
        testData.verified("PHOTOGRAPHER", "STANDARD", "Marseille", 380, 4.5);
        UUID parisian = testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 420, 4.5);
        testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 400, 4.0); // moins bien noté

        String id = createSubmittedBrief(brand, "Portrait / Headshot", "SUGGEST", "STANDARD", 1000, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        assertThat(result).hasSize(1);
        assertThat(memberIds(result.get(0))).containsExactly(parisian);
    }

    @Test
    void ratingBeatsProximity() throws Exception {
        Account brand = registerBrand("Acme");
        UUID farButBetter = testData.verified("PHOTOGRAPHER", "STANDARD", "Marseille", 380, 4.9);
        testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 400, 4.0);

        String id = createSubmittedBrief(brand, "Portrait / Headshot", "SUGGEST", "STANDARD", 1000, "Paris", Map.of());

        assertThat(memberIds(teams(brand, id).get(0))).containsExactly(farButBetter);
    }

    @Test
    void creatorsOfAnotherTierAreNeverMixedIn() throws Exception {
        Account brand = registerBrand("Acme");
        UUID premium = testData.verified("PHOTOGRAPHER", "PREMIUM", "Paris", 800, 5.0);
        UUID standard = testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 400, 3.0);

        String id = createSubmittedBrief(brand, "Portrait / Headshot", "SUGGEST", "STANDARD", 1000, "Paris", Map.of());

        JsonNode result = teams(brand, id);
        assertThat(result).hasSize(2); // pas de créateur BUDGET_FRIENDLY : pas d'équipe pour ce palier
        assertThat(memberIds(teamOfTier(result, "STANDARD"))).containsExactly(standard);
        assertThat(memberIds(teamOfTier(result, "PREMIUM"))).containsExactly(premium);
        assertThat(teamOfTier(result, "BUDGET_FRIENDLY")).isNull();
    }

    // ------------------------------------------------------------------ sélection

    @Test
    void selectingATeamAcceptsItAndRejectsTheOthers() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();
        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 3000, "Paris", Map.of());
        JsonNode proposed = teams(brand, id);
        String standardId = teamOfTier(proposed, "STANDARD").get("id").asText();

        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + standardId + "/select", brand.accessToken(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        JsonNode after = teams(brand, id);
        for (JsonNode t : after) {
            assertThat(t.get("status").asText()).isEqualTo(t.get("id").asText().equals(standardId) ? "ACCEPTED" : "REJECTED");
        }
    }

    @Test
    void aSecondSelectionIsRefused() throws Exception {
        Account brand = registerBrand("Acme");
        seedThirtyCreators();
        String id = createSubmittedBrief(brand, "Fashion Lookbook", "SUGGEST", "STANDARD", 3000, "Paris", Map.of());
        JsonNode proposed = teams(brand, id);
        String first = teamOfTier(proposed, "STANDARD").get("id").asText();
        String second = teamOfTier(proposed, "PREMIUM").get("id").asText();
        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + first + "/select", brand.accessToken(), null)
                .andExpect(status().isOk());

        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + second + "/select", brand.accessToken(), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROPOSAL_ALREADY_SELECTED"));
        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + first + "/select", brand.accessToken(), null)
                .andExpect(status().isConflict());
    }

    @Test
    void unknownTeamIs404AndForeignBriefsAreInvisible() throws Exception {
        Account owner = registerBrand("Owner");
        Account other = registerBrand("Other");
        seedThirtyCreators();
        String id = createSubmittedBrief(owner, "Fashion Lookbook", "SUGGEST", "STANDARD", 3000, "Paris", Map.of());
        String teamId = teams(owner, id).get(0).get("id").asText();

        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + UUID.randomUUID() + "/select", owner.accessToken(), null)
                .andExpect(status().isNotFound());
        getJson("/api/v1/briefs/" + id + "/suggested-teams", other.accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + teamId + "/select", other.accessToken(), null)
                .andExpect(status().isNotFound());
        postJson("/api/v1/briefs/" + id + "/team", other.accessToken(), Map.of("members", List.of())).andExpect(status().is4xxClientError());
        getJson("/api/v1/briefs/" + id + "/campaign-proposals", other.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void matchingEndpointsAreReservedToBrands() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = registerCreator("Snoop", "MODEL");
        Account admin = adminAccount();
        String id = createSubmittedBrief(brand, "Portrait / Headshot", "SUGGEST", "STANDARD", 1000, "Paris", Map.of());

        getJson("/api/v1/briefs/" + id + "/suggested-teams", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/briefs/" + id + "/suggested-teams", admin.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/briefs/" + id + "/suggested-teams", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/briefs/" + id + "/campaign-proposals", creator.accessToken()).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ BUILD

    @Test
    void buildBasketShowsTheLiveTotalAgainstTheBudget() throws Exception {
        Account brand = registerBrand("Acme");
        UUID videographer = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        UUID editor = testData.verified("EDITOR", "STANDARD", "Paris", 300, 4.0);
        UUID pricey = testData.verified("PRODUCER", "PREMIUM", "Paris", 5000, 4.0);
        String id = createSubmittedBrief(brand, "Social Reel", "BUILD", "STANDARD", 1500, "Paris", Map.of());
        assertThat(briefStatus(brand, id)).isEqualTo("SUBMITTED"); // BUILD : pas de génération automatique

        postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), Map.of("members", List.of(
                Map.of("creatorId", videographer.toString(), "role", "VIDEOGRAPHER"),
                Map.of("creatorId", editor.toString(), "role", "EDITOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.team.totalCost").value(800.0))
                .andExpect(jsonPath("$.briefBudget").value(1500.0))
                .andExpect(jsonPath("$.remaining").value(700.0))
                .andExpect(jsonPath("$.withinBudget").value(true))
                .andExpect(jsonPath("$.team.members.length()").value(2))
                .andExpect(jsonPath("$.team.status").value("PENDING"));
        assertThat(briefStatus(brand, id)).isEqualTo("MATCHED");

        // le panier est remplacé, pas cumulé
        postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), Map.of("members", List.of(
                Map.of("creatorId", videographer.toString(), "role", "VIDEOGRAPHER"))))
                .andExpect(jsonPath("$.team.totalCost").value(500.0))
                .andExpect(jsonPath("$.remaining").value(1000.0));
        assertThat(teams(brand, id)).hasSize(1);

        // dépasser le budget n'est pas une erreur : l'app l'affiche en direct
        postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), Map.of("members", List.of(
                Map.of("creatorId", videographer.toString(), "role", "VIDEOGRAPHER"),
                Map.of("creatorId", pricey.toString(), "role", "PRODUCER"))))
                .andExpect(jsonPath("$.team.totalCost").value(5500.0))
                .andExpect(jsonPath("$.remaining").value(-4000.0))
                .andExpect(jsonPath("$.withinBudget").value(false));
    }

    @Test
    void buildBasketRejectsInvalidMembersWithTheFullList() throws Exception {
        Account brand = registerBrand("Acme");
        UUID ok = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        UUID unverified = testData.creator("EDITOR", "STANDARD", "Paris", 300, 350, 4.0, 5, true, false);
        UUID unavailable = testData.creator("EDITOR", "STANDARD", "Paris", 300, 350, 4.0, 5, false, true);
        UUID blocked = testData.creator("EDITOR", "STANDARD", "Paris", 300, 350, 4.0, 5, true, true);
        testData.block(blocked, today().plusDays(11), today().plusDays(12));
        UUID noRate = testData.verified("EDITOR", "STANDARD", "Paris", 300, 4.0);
        jdbc.update("UPDATE creators SET rate_min = NULL, rate_max = NULL WHERE id = ?", noRate);
        String id = createSubmittedBrief(brand, "Social Reel", "BUILD", "STANDARD", 1500, "Paris", Map.of());

        String response = postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), Map.of("members", List.of(
                Map.of("creatorId", ok.toString(), "role", "VIDEOGRAPHER"),
                Map.of("creatorId", ok.toString(), "role", "EDITOR"),                       // doublon
                Map.of("creatorId", unverified.toString(), "role", "EDITOR"),               // non vérifié
                Map.of("creatorId", unavailable.toString(), "role", "EDITOR"),              // indisponible
                Map.of("creatorId", blocked.toString(), "role", "EDITOR"),                  // période bloquée
                Map.of("creatorId", noRate.toString(), "role", "EDITOR"),                   // pas de tarif
                Map.of("creatorId", UUID.randomUUID().toString(), "role", "EDITOR"),        // inconnu
                Map.of("creatorId", testData.verified("MODEL", "STANDARD", "Paris", 100, 4.0).toString(), "role", "DA"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TEAM_INVALID"))
                .andReturn().getResponse().getContentAsString();

        for (String code : new String[]{"DUPLICATE_MEMBER", "CREATOR_NOT_VERIFIED", "CREATOR_UNAVAILABLE", "RATE_MISSING",
                "CREATOR_NOT_FOUND", "ROLE_NOT_OFFERED"}) {
            assertThat(response).as(code).contains("\"code\":\"" + code + "\"");
        }
        assertThat(briefStatus(brand, id)).isEqualTo("SUBMITTED"); // rien n'a été enregistré
        assertThat(teams(brand, id)).isEmpty();
    }

    @Test
    void basketSizeAndModeAreValidated() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creator = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        String build = createSubmittedBrief(brand, "Social Reel", "BUILD", "STANDARD", 1500, "Paris", Map.of());
        String suggest = createSubmittedBrief(brand, "Social Reel", "SUGGEST", "STANDARD", 1500, "Paris", Map.of());
        Map<String, Object> one = Map.of("members", List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER")));

        postJson("/api/v1/briefs/" + build + "/team", brand.accessToken(), Map.of("members", List.of())).andExpect(status().isBadRequest());
        List<Map<String, String>> nine = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            nine.add(Map.of("creatorId", UUID.randomUUID().toString(), "role", "MODEL"));
        }
        postJson("/api/v1/briefs/" + build + "/team", brand.accessToken(), Map.of("members", nine)).andExpect(status().isBadRequest());
        postJson("/api/v1/briefs/" + suggest + "/team", brand.accessToken(), one)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_MODE_MISMATCH"));

        Map<String, Object> draft = new HashMap<>(Map.of("bookingMode", "BUILD"));
        String draftId = body(postJson("/api/v1/briefs", brand.accessToken(), draft).andExpect(status().isCreated())).get("id").asText();
        postJson("/api/v1/briefs/" + draftId + "/team", brand.accessToken(), one)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRIEF_NOT_SUBMITTED"));
    }

    @Test
    void aBuildTeamCanBeSelectedAndThenFrozen() throws Exception {
        Account brand = registerBrand("Acme");
        UUID creator = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        String id = createSubmittedBrief(brand, "Social Reel", "BUILD", "STANDARD", 1500, "Paris", Map.of());
        Map<String, Object> basket = Map.of("members", List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER")));
        String teamId = body(postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), basket)).get("team").get("id").asText();

        postJson("/api/v1/briefs/" + id + "/suggested-teams/" + teamId + "/select", brand.accessToken(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));

        postJson("/api/v1/briefs/" + id + "/team", brand.accessToken(), basket)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROPOSAL_ALREADY_SELECTED"));
    }

    // ------------------------------------------------------------------ CURATED

    @Test
    void adminWritesCuratedTeamsWithAMoodboardAndTheBrandSeesThem() throws Exception {
        Account brand = registerBrand("Acme");
        Account admin = adminAccount();
        UUID videographer = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        UUID editor = testData.verified("EDITOR", "STANDARD", "Paris", 300, 4.0);
        String id = createSubmittedBrief(brand, "Social Reel", "CURATED", "STANDARD", 1500, "Paris", Map.of());

        getJson("/api/v1/admin/briefs?status=SUBMITTED&bookingMode=CURATED&size=100", admin.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')]").isNotEmpty());

        postJson("/api/v1/admin/briefs/" + id + "/curated-teams", admin.accessToken(), Map.of(
                "name", "Équipe Éditoriale", "description", "Sélection sur mesure",
                "moodboardUrl", "https://cdn.example.com/moodboards/42.pdf",
                "members", List.of(Map.of("creatorId", videographer.toString(), "role", "VIDEOGRAPHER"),
                        Map.of("creatorId", editor.toString(), "role", "EDITOR"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.generatedBy").value("ADMIN"))
                .andExpect(jsonPath("$.moodboardUrl").value("https://cdn.example.com/moodboards/42.pdf"))
                .andExpect(jsonPath("$.totalCost").value(800.0));
        postJson("/api/v1/admin/briefs/" + id + "/curated-teams", admin.accessToken(), Map.of(
                "name", "Option 2", "members", List.of(Map.of("creatorId", videographer.toString(), "role", "VIDEOGRAPHER"))))
                .andExpect(status().isCreated());

        assertThat(briefStatus(brand, id)).isEqualTo("MATCHED");
        JsonNode proposals = teams(brand, id);
        assertThat(proposals).hasSize(2);
        assertThat(proposals.findValuesAsText("name")).contains("Équipe Éditoriale", "Option 2");
    }

    @Test
    void curatedTeamsAreAdminOnlyAndValidated() throws Exception {
        Account brand = registerBrand("Acme");
        Account admin = adminAccount();
        UUID creator = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 500, 4.5);
        UUID unverified = testData.creator("EDITOR", "STANDARD", "Paris", 300, 350, 4.0, 5, true, false);
        String curated = createSubmittedBrief(brand, "Social Reel", "CURATED", "STANDARD", 1500, "Paris", Map.of());
        String suggest = createSubmittedBrief(brand, "Social Reel", "SUGGEST", "STANDARD", 1500, "Paris", Map.of());
        Map<String, Object> body = Map.of("name", "Team", "members",
                List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER")));

        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", brand.accessToken(), body).andExpect(status().isForbidden());
        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", null, body).andExpect(status().isUnauthorized());
        getJson("/api/v1/admin/briefs", brand.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/admin/briefs/" + suggest + "/curated-teams", admin.accessToken(), body)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_MODE_MISMATCH"));
        postJson("/api/v1/admin/briefs/" + UUID.randomUUID() + "/curated-teams", admin.accessToken(), body)
                .andExpect(status().isNotFound());
        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", admin.accessToken(), Map.of("name", "T",
                "moodboardUrl", "javascript:alert(1)", "members", List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER"))))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", admin.accessToken(), Map.of("name", " ",
                "members", List.of(Map.of("creatorId", creator.toString(), "role", "VIDEOGRAPHER"))))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/briefs/" + curated + "/curated-teams", admin.accessToken(), Map.of("name", "T",
                "members", List.of(Map.of("creatorId", unverified.toString(), "role", "EDITOR"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("CREATOR_NOT_VERIFIED"));
    }

    // ------------------------------------------------------------------ campagnes S / M / L

    private JsonNode campaignProposals(Account brand, String briefId) throws Exception {
        return body(getJson("/api/v1/briefs/" + briefId + "/campaign-proposals", brand.accessToken()).andExpect(status().isOk()));
    }

    @Test
    void mediumCampaignGetsThreeProposalsWithinBudgetAndWithDeliverables() throws Exception {
        Account brand = registerBrand("Acme");

        String id = createSubmittedBrief(brand, "Campaign Production", "SUGGEST", "STANDARD", 5000, "Paris",
                Map.of("campaignSize", "M"));

        assertThat(briefStatus(brand, id)).isEqualTo("MATCHED");
        JsonNode proposals = campaignProposals(brand, id);
        assertThat(proposals).hasSize(3);
        BigDecimal previous = BigDecimal.ZERO;
        for (JsonNode p : proposals) {
            assertThat(p.get("campaignSize").asText()).isEqualTo("M");
            assertThat(p.get("totalCost").decimalValue()).isLessThanOrEqualTo(BigDecimal.valueOf(5000)).isGreaterThan(previous);
            previous = p.get("totalCost").decimalValue();
            assertThat(p.get("status").asText()).isEqualTo("PENDING");
            assertThat(p.get("deliverablesDescription").asText()).contains("15–30 photos").contains("2–4 vidéos");
            assertThat(p.get("name").asText()).startsWith("Campagne M");
        }
        assertThat(proposals.findValuesAsText("budgetTier")).containsExactly("BUDGET_FRIENDLY", "STANDARD", "PREMIUM");
    }

    @Test
    void everySizeAtItsMinimumBudgetGetsTwoToThreeProposals() throws Exception {
        Account brand = registerBrand("Acme");

        for (Object[] sizeAndBudget : new Object[][]{{"S", 1000}, {"M", 3500}, {"L", 10_000}}) {
            String id = createSubmittedBrief(brand, "Campaign Production", "SUGGEST", "STANDARD",
                    (Integer) sizeAndBudget[1], "Paris", Map.of("campaignSize", sizeAndBudget[0]));

            JsonNode proposals = campaignProposals(brand, id);

            assertThat(proposals.size()).as("proposals for size " + sizeAndBudget[0]).isBetween(2, 3);
            for (JsonNode p : proposals) {
                assertThat(p.get("totalCost").decimalValue()).isLessThanOrEqualTo(BigDecimal.valueOf((Integer) sizeAndBudget[1]));
            }
        }
    }

    @Test
    void curatedCampaignBriefsAreNotGeneratedAutomatically() throws Exception {
        Account brand = registerBrand("Acme");

        String id = createSubmittedBrief(brand, "Multi-channel Campaign", "CURATED", "STANDARD", 10_000, "Paris",
                Map.of("campaignSize", "L"));

        assertThat(campaignProposals(brand, id)).isEmpty(); // CURATED : l'équipe de l'admin fait la proposition
        assertThat(briefStatus(brand, id)).isEqualTo("SUBMITTED");
    }

    @Test
    void selectingACampaignProposalRejectsTheOthers() throws Exception {
        Account brand = registerBrand("Acme");
        String id = createSubmittedBrief(brand, "Campaign Production", "SUGGEST", "STANDARD", 5000, "Paris",
                Map.of("campaignSize", "M"));
        JsonNode proposals = campaignProposals(brand, id);
        String chosen = proposals.get(1).get("id").asText();

        postJson("/api/v1/briefs/" + id + "/campaign-proposals/" + chosen + "/select", brand.accessToken(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));

        for (JsonNode p : campaignProposals(brand, id)) {
            assertThat(p.get("status").asText()).isEqualTo(p.get("id").asText().equals(chosen) ? "ACCEPTED" : "REJECTED");
        }
        postJson("/api/v1/briefs/" + id + "/campaign-proposals/" + proposals.get(0).get("id").asText() + "/select",
                brand.accessToken(), null).andExpect(status().isConflict());
        postJson("/api/v1/briefs/" + id + "/campaign-proposals/" + UUID.randomUUID() + "/select", brand.accessToken(), null)
                .andExpect(status().isNotFound());
    }
}
