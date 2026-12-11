package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Avis publics sur les profils et réponse unique de la personne évaluée. */
class PublicReviewIT extends AbstractPaymentTest {

    private void review(UUID bookingId, UUID reviewer, UUID reviewee, int rating, String comment) {
        jdbc.update("INSERT INTO reviews (booking_id, reviewer_id, reviewee_id, rating, comment) VALUES (?, ?, ?, ?, ?)",
                bookingId, reviewer, reviewee, rating, comment);
    }

    private UUID brandIdOf(Account brand) {
        return jdbc.queryForObject("SELECT id FROM brands WHERE user_id = ?", UUID.class, brand.userId());
    }

    @Test
    void anyoneCanReadTheReviewsOfAVerifiedCreatorWithTheReviewerName() throws Exception {
        Scenario s = scenario();
        review(UUID.fromString(s.bookingId), s.brand.userId(), s.videographer.userId(), 5, "Excellent travail");

        JsonNode page = body(getJson("/api/v1/creators/" + s.videographerId + "/reviews", registerBrand("Autre").accessToken())
                .andExpect(status().isOk()));

        assertThat(page.get("content")).hasSize(1);
        JsonNode r = page.get("content").get(0);
        assertThat(r.get("rating").asInt()).isEqualTo(5);
        assertThat(r.get("comment").asText()).isEqualTo("Excellent travail");
        assertThat(r.get("reviewerName").asText()).isNotBlank();
        assertThat(r.path("reply").isMissingNode() || r.get("reply").isNull()).as("pas encore de réponse").isTrue();
        assertThat(r.get("canReply").asBoolean()).as("un tiers ne peut pas répondre").isFalse();
    }

    @Test
    void theReviewedCreatorRepliesOnceAndNobodyElseCan() throws Exception {
        Scenario s = scenario();
        review(UUID.fromString(s.bookingId), s.brand.userId(), s.videographer.userId(), 3, "Correct");
        String url = "/api/v1/creators/" + s.videographerId + "/reviews";
        JsonNode mine = body(getJson(url, s.videographer.accessToken()).andExpect(status().isOk())).get("content").get(0);
        assertThat(mine.get("canReply").asBoolean()).isTrue();
        String reviewId = mine.get("id").asText();

        // la marque auteure ne répond pas à son propre avis ; un autre créateur non plus (404 : l'avis ne lui est pas révélé)
        postJson("/api/v1/reviews/" + reviewId + "/reply", s.brand.accessToken(), Map.of("reply", "Merci")).andExpect(status().isNotFound());
        postJson("/api/v1/reviews/" + reviewId + "/reply", s.audio.accessToken(), Map.of("reply", "Merci")).andExpect(status().isNotFound());
        postJson("/api/v1/reviews/" + reviewId + "/reply", s.videographer.accessToken(), Map.of("reply", "  ")).andExpect(status().isBadRequest());
        postJson("/api/v1/reviews/" + reviewId + "/reply", s.videographer.accessToken(), Map.of("reply", "x".repeat(1001)))
                .andExpect(status().isBadRequest());

        postJson("/api/v1/reviews/" + reviewId + "/reply", s.videographer.accessToken(), Map.of("reply", "  Merci pour votre confiance  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Merci pour votre confiance"))
                .andExpect(jsonPath("$.canReply").value(false));
        postJson("/api/v1/reviews/" + reviewId + "/reply", s.videographer.accessToken(), Map.of("reply", "Encore"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_ALREADY_REPLIED"));

        // la réponse est publique
        JsonNode after = body(getJson(url, s.brand.accessToken()).andExpect(status().isOk())).get("content").get(0);
        assertThat(after.get("reply").asText()).isEqualTo("Merci pour votre confiance");
        assertThat(after.get("repliedAt").isNull()).isFalse();
    }

    @Test
    void creatorsReviewTheBrandAndTheBrandCanReply() throws Exception {
        Scenario s = scenario();
        review(UUID.fromString(s.bookingId), s.videographer.userId(), s.brand.userId(), 4, "Brief clair");
        String url = "/api/v1/brands/" + brandIdOf(s.brand) + "/reviews";

        JsonNode seen = body(getJson(url, s.audio.accessToken()).andExpect(status().isOk())).get("content").get(0);
        assertThat(seen.get("comment").asText()).isEqualTo("Brief clair");
        assertThat(seen.get("reviewerName").asText()).isNotBlank();
        assertThat(seen.get("canReply").asBoolean()).isFalse();

        JsonNode mine = body(getJson(url, s.brand.accessToken()).andExpect(status().isOk())).get("content").get(0);
        assertThat(mine.get("canReply").asBoolean()).isTrue();
        postJson("/api/v1/reviews/" + mine.get("id").asText() + "/reply", s.brand.accessToken(), Map.of("reply", "Merci !"))
                .andExpect(status().isOk());
    }

    @Test
    void theReviewsOfAnUnverifiedCreatorAreHiddenExceptFromItsOwner() throws Exception {
        Scenario s = scenario();
        review(UUID.fromString(s.bookingId), s.brand.userId(), s.audio.userId(), 4, "Bien");
        jdbc.update("UPDATE creators SET verification_status = 'PENDING' WHERE id = ?", s.audioId);
        String url = "/api/v1/creators/" + s.audioId + "/reviews";

        getJson(url, registerBrand("Autre").accessToken()).andExpect(status().isNotFound());
        getJson(url, s.audio.accessToken()).andExpect(status().isOk());
        getJson(url, adminAccount().accessToken()).andExpect(status().isOk());
        getJson("/api/v1/creators/" + UUID.randomUUID() + "/reviews", s.brand.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void reviewsArePagedNewestFirst() throws Exception {
        Scenario s = scenario();
        UUID booking = UUID.fromString(s.bookingId);
        review(booking, s.brand.userId(), s.videographer.userId(), 1, "ancien");
        jdbc.update("UPDATE reviews SET created_at = now() - interval '2 days' WHERE comment = 'ancien' AND booking_id = ?", booking);
        review(booking, s.audio.userId(), s.videographer.userId(), 5, "récent");

        JsonNode page = body(getJson("/api/v1/creators/" + s.videographerId + "/reviews?size=1", s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(page.get("totalElements").asInt()).isEqualTo(2);
        assertThat(page.get("content")).hasSize(1);
        assertThat(page.get("content").get(0).get("comment").asText()).isEqualTo("récent");
    }
}
