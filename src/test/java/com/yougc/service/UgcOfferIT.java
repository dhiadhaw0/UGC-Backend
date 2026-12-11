package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Réponses aux offres, remplacement automatique, expiration et effet sur les scores de fiabilité. */
class UgcOfferIT extends AbstractUgcTest {

    /** Campagne de 3 créateurs en MATCHING, offres envoyées ; {@code spares} créateurs de réserve de même profil. */
    private record Setup(Account brand, String id, List<JsonNode> creators) {
    }

    private Setup offered(double price, int budget, int spares, double sparePrice) throws Exception {
        List<UUID> core = ugcCreators(3, price, 20_000);
        core.forEach(c -> categorize(c, "Beauty"));
        for (int i = 0; i < spares; i++) {
            UUID spare = ugcCreator(sparePrice, 20_000);
            categorize(spare, "Beauty");
        }
        Account brand = registerBrand("Offer Brand");
        String id = createCampaign(brand, 3, budget, false);
        postJson("/api/v1/ugc/campaigns/" + id + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        // les 3 créateurs de base sont choisis explicitement : les réserves restent hors campagne
        postJson("/api/v1/ugc/campaigns/" + id + "/shortlist/confirm", brand.accessToken(),
                java.util.Map.of("creatorIds", core.stream().map(UUID::toString).toList())).andExpect(status().isOk());
        sendAllOffers(brand, id);
        return new Setup(brand, id, campaignCreators(brand, id, null));
    }

    private JsonNode creatorRow(Setup s, String ccId) throws Exception {
        for (JsonNode c : campaignCreators(s.brand(), s.id(), null)) {
            if (c.get("id").asText().equals(ccId)) {
                return c;
            }
        }
        throw new IllegalStateException("no campaign creator " + ccId);
    }

    @Test
    void acceptingAnOfferNotifiesTheBrandAndCannotBeUndone() throws Exception {
        Setup s = offered(100, 400, 0, 100);
        JsonNode first = s.creators().get(0);
        Account creator = accountOfCreator(UUID.fromString(first.get("creatorId").asText()));

        respond(creator, first.get("id").asText(), true).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertThat(creatorRow(s, first.get("id").asText()).get("status").asText()).isEqualTo("ACCEPTED");
        assertThat(creatorRow(s, first.get("id").asText()).has("respondedAt")).isTrue();
        assertThat(countOf(notificationTypes(s.brand()), "UGC_OFFER_ACCEPTED")).isEqualTo(1);

        respond(creator, first.get("id").asText(), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_NOT_OPEN"));
        respond(creator, first.get("id").asText(), false).andExpect(status().isConflict());
        // un créateur accepté qui ne se rétracte pas : son prix reste dans le budget engagé
        assertThat(dashboard(s.brand(), s.id()).get("committedAmount").decimalValue()).isEqualByComparingTo("300");
    }

    @Test
    void onlyTheInvitedCreatorAnswersAndOnlyAfterTheOfferWasSent() throws Exception {
        List<UUID> pool = ugcCreators(4, 100, 20_000);
        Account brand = registerBrand("Strict Offers");
        String id = createCampaign(brand, 3, 400, false);
        matchCampaign(brand, id);
        List<JsonNode> rows = campaignCreators(brand, id, null);
        String ccId = rows.get(0).get("id").asText();
        Account invited = accountOfCreator(UUID.fromString(rows.get(0).get("creatorId").asText()));

        respond(invited, ccId, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_NOT_OPEN")); // pas encore envoyée
        sendAllOffers(brand, id);
        UUID someoneElse = pool.stream().filter(c -> !c.toString().equals(rows.get(0).get("creatorId").asText())).findFirst().orElseThrow();
        respond(accountOfCreator(someoneElse), ccId, true).andExpect(status().isNotFound());
        respond(brand, ccId, true).andExpect(status().isForbidden());
        respond(adminAccount(), ccId, true).andExpect(status().isForbidden());
        respond(invited, UUID.randomUUID().toString(), true).andExpect(status().isNotFound());
        respond(invited, ccId, true).andExpect(status().isOk());
    }

    @Test
    void decliningProposesTheClosestBrandFitWithinTheRemainingBudget() throws Exception {
        Setup s = offered(100, 400, 0, 100);
        // deux réserves de même prix : l'une proche en Brand Fit (Beauty), l'autre éloignée (catégorie sans rapport)
        UUID close = ugcCreator(100, 20_000);
        categorize(close, "Beauty");
        tag(close, "TONE", "Fun");
        UUID far = ugcCreator(100, 20_000);
        categorize(far, "Food");

        JsonNode lost = s.creators().get(0);
        Account decliner = accountOfCreator(UUID.fromString(lost.get("creatorId").asText()));
        respond(decliner, lost.get("id").asText(), false).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REPLACED"));

        JsonNode after = creatorRow(s, lost.get("id").asText());
        assertThat(after.get("status").asText()).isEqualTo("REPLACED");
        String replacementId = after.get("replacedById").asText();
        JsonNode replacement = creatorRow(s, replacementId);
        assertThat(replacement.get("creatorId").asText()).isEqualTo(close.toString());
        assertThat(replacement.get("status").asText()).isEqualTo("PENDING");
        assertThat(replacement.has("offerQueuedAt")).isTrue();
        assertThat(replacement.has("offeredAt")).isFalse(); // le remplaçant passe par la même file d'envoi

        assertThat(countOf(notificationTypes(s.brand()), "UGC_OFFER_DECLINED")).isEqualTo(1);
        Account replacementAccount = accountOfCreator(close);
        getJson("/api/v1/ugc/offers", replacementAccount.accessToken()).andExpect(jsonPath("$.content.length()").value(0));
        getJson("/api/v1/ugc/offers/" + replacementId, replacementAccount.accessToken()).andExpect(status().isNotFound()); // pas encore envoyée
        assertThat(offerService.dispatchQueued()).isEqualTo(1);
        getJson("/api/v1/ugc/offers", replacementAccount.accessToken()).andExpect(jsonPath("$.content.length()").value(1));
        // une offre se relit seule ; ni une autre créatrice, ni une marque, ne peuvent la lire
        getJson("/api/v1/ugc/offers/" + replacementId, replacementAccount.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignCreatorId").value(replacementId)).andExpect(jsonPath("$.status").value("PENDING"));
        getJson("/api/v1/ugc/offers/" + replacementId, decliner.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/ugc/offers/" + replacementId, s.brand().accessToken()).andExpect(status().isForbidden());
        assertThat(countOf(notificationTypes(replacementAccount), "UGC_OFFER")).isEqualTo(1);
        respond(replacementAccount, replacementId, true).andExpect(status().isOk());

        // le refus ne coûte rien : le budget engagé reste celui de 3 créateurs
        assertThat(dashboard(s.brand(), s.id()).get("committedAmount").decimalValue()).isEqualByComparingTo("300");
        // le créateur qui a refusé n'est jamais reproposé
        getJson("/api/v1/ugc/campaigns/" + s.id() + "/shortlist", s.brand().accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[?(@.creatorId=='" + lost.get("creatorId").asText() + "')]").isEmpty());
    }

    @Test
    void noReplacementWhenNobodyFitsTheRemainingBudget() throws Exception {
        Setup s = offered(100, 300, 2, 150); // budget 300 = 3 × 100 : une réserve à 150 € ne tient pas
        JsonNode lost = s.creators().get(0);
        respond(accountOfCreator(UUID.fromString(lost.get("creatorId").asText())), lost.get("id").asText(), false)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED"));
        JsonNode after = creatorRow(s, lost.get("id").asText());
        assertThat(after.get("status").asText()).isEqualTo("DECLINED");
        assertThat(after.has("replacedById")).isFalse();
        assertThat(campaignCreators(s.brand(), s.id(), null)).hasSize(3);
    }

    @Test
    void anOfferThatIsNotAnsweredExpiresAndIsReplaced() throws Exception {
        Setup s = offered(100, 600, 3, 100);
        JsonNode answered = s.creators().get(0);
        respond(accountOfCreator(UUID.fromString(answered.get("creatorId").asText())), answered.get("id").asText(), true).andExpect(status().isOk());

        clock.advance(Duration.ofHours(47));
        assertThat(offerService.expireOffers()).isZero(); // invite_expiry_hours = 48
        clock.advance(Duration.ofHours(2));
        // trop tard : le créateur voit l'offre expirée avant même le passage de la tâche
        JsonNode silent = s.creators().get(1);
        respond(accountOfCreator(UUID.fromString(silent.get("creatorId").asText())), silent.get("id").asText(), true)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_EXPIRED"));

        assertThat(offerService.expireOffers()).isEqualTo(2);
        assertThat(offerService.expireOffers()).isZero(); // rejouer ne change rien
        Set<String> statuses = new HashSet<>();
        for (JsonNode c : campaignCreators(s.brand(), s.id(), null)) {
            statuses.add(c.get("status").asText());
        }
        assertThat(statuses).containsExactlyInAnyOrder("ACCEPTED", "REPLACED", "PENDING");
        assertThat(campaignCreators(s.brand(), s.id(), "REPLACED")).hasSize(2);
        assertThat(campaignCreators(s.brand(), s.id(), "PENDING")).hasSize(2); // deux remplaçants en file
        assertThat(campaignCreators(s.brand(), s.id(), "ACCEPTED")).hasSize(1);
        assertThat(countOf(notificationTypes(s.brand()), "UGC_OFFER_DECLINED")).isEqualTo(2);
    }

    @Test
    void aDeclineLowersTheReliabilityScoreAndIsRecordedInTheHistory() throws Exception {
        Setup s = offered(100, 300, 0, 100);
        JsonNode lost = s.creators().get(0);
        UUID creatorId = UUID.fromString(lost.get("creatorId").asText());
        respond(accountOfCreator(creatorId), lost.get("id").asText(), false).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT reliability_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, creatorId))
                .isEqualByComparingTo("95"); // 100 − 5 × 1 refus
        assertThat(jdbc.queryForObject("SELECT acceptance_rate FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, creatorId))
                .isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT declines FROM creator_score_history WHERE creator_id = ?", Integer.class, creatorId)).isEqualTo(1);
        // les créateurs qui acceptent gardent une fiabilité intacte
        UUID other = UUID.fromString(s.creators().get(1).get("creatorId").asText());
        respond(accountOfCreator(other), s.creators().get(1).get("id").asText(), true).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT reliability_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, other))
                .isEqualByComparingTo("100");
    }

    @Test
    void nobodyAnswersOnceTheCampaignIsNoLongerMatching() throws Exception {
        Setup s = offered(100, 400, 0, 100);
        postJson("/api/v1/ugc/campaigns/" + s.id() + "/cancel", s.brand().accessToken(), null).andExpect(status().isOk());
        JsonNode any = campaignCreators(s.brand(), s.id(), null).get(0);
        // l'offre a été retirée à l'annulation
        respond(accountOfCreator(UUID.fromString(any.get("creatorId").asText())), any.get("id").asText(), true)
                .andExpect(status().isConflict());
    }
}
