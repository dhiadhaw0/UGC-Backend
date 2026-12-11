package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profil enrichi : déclaratif (compétences, langues, certifications, études de cas) et chiffres calculés. */
class CreatorEnrichmentIT extends AbstractPaymentTest {

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }

    private JsonNode enrichmentOf(UUID creatorId, String token) throws Exception {
        return body(getJson("/api/v1/creators/" + creatorId + "/enrichment", token).andExpect(status().isOk()));
    }

    @Test
    void theCreatorDescribesHerProfileAndEveryoneReadsItNormalised() throws Exception {
        Scenario s = scenario();
        Map<String, Object> update = Map.of(
                "skills", List.of("Photoshop", "  photoshop ", "Montage"),
                "languages", List.of("fr", "ar", "fr"),
                "sectors", List.of("FASHION", "FOOD"),
                "introVideoUrl", "https://video.test/intro",
                "turnaroundDays", 7);
        putJson("/api/v1/creators/me/enrichment", s.videographer.accessToken(), update).andExpect(status().isOk());

        JsonNode seen = enrichmentOf(s.videographerId, s.brand.accessToken());
        assertThat(texts(seen.get("skills"))).containsExactly("Montage", "Photoshop");
        assertThat(texts(seen.get("languages"))).containsExactly("ar", "fr");
        assertThat(texts(seen.get("sectors"))).containsExactlyInAnyOrder("FASHION", "FOOD");
        assertThat(seen.get("introVideoUrl").asText()).isEqualTo("https://video.test/intro");
        assertThat(seen.get("turnaroundDays").asInt()).isEqualTo(7);
    }

    @Test
    void invalidValuesAreRejectedAndOnlyACreatorCanEdit() throws Exception {
        Scenario s = scenario();
        String creator = s.videographer.accessToken();
        putJson("/api/v1/creators/me/enrichment", creator, Map.of("languages", List.of("FR"))).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/enrichment", creator, Map.of("introVideoUrl", "javascript:alert(1)")).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/enrichment", creator, Map.of("turnaroundDays", 0)).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/enrichment", creator, Map.of("skills", List.of("x".repeat(41)))).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/enrichment", creator, Map.of("skills", List.of(" "))).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/enrichment", s.brand.accessToken(), Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void anUnverifiedProfileIsHiddenFromOthersButVisibleToItsOwner() throws Exception {
        Account pending = registerCreator("Nouveau", "PHOTOGRAPHER");
        UUID id = creatorIdOf(pending);
        getJson("/api/v1/creators/" + id + "/enrichment", registerBrand("Autre").accessToken()).andExpect(status().isNotFound());
        enrichmentOf(id, pending.accessToken());
    }

    @Test
    void certificationsAreOwnedAndLimited() throws Exception {
        Scenario s = scenario();
        String creator = s.videographer.accessToken();
        JsonNode created = body(postJson("/api/v1/creators/me/certifications", creator,
                Map.of("name", " Adobe Certified ", "issuer", "Adobe", "year", 2024)).andExpect(status().isCreated()));
        assertThat(created.get("name").asText()).isEqualTo("Adobe Certified");
        String id = created.get("id").asText();

        postJson("/api/v1/creators/me/certifications", creator, Map.of("name", " ")).andExpect(status().isBadRequest());
        postJson("/api/v1/creators/me/certifications", creator, Map.of("name", "X", "year", 1900)).andExpect(status().isBadRequest());
        deleteJson("/api/v1/creators/me/certifications/" + id, s.audio.accessToken()).andExpect(status().isNotFound());

        for (int i = 1; i < 10; i++) {
            postJson("/api/v1/creators/me/certifications", creator, Map.of("name", "C" + i)).andExpect(status().isCreated());
        }
        postJson("/api/v1/creators/me/certifications", creator, Map.of("name", "Trop"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CERTIFICATION_LIMIT_REACHED"));

        deleteJson("/api/v1/creators/me/certifications/" + id, creator).andExpect(status().isNoContent());
        assertThat(enrichmentOf(s.videographerId, s.brand.accessToken()).get("certifications")).hasSize(9);
    }

    @Test
    void caseStudiesCanBeAddedEditedAndRemovedByTheirOwnerOnly() throws Exception {
        Scenario s = scenario();
        String creator = s.videographer.accessToken();
        JsonNode created = body(postJson("/api/v1/creators/me/case-studies", creator, Map.of("title", "Lancement Atlas",
                "clientName", "Atlas", "challenge", "Peu de notoriété", "solution", "Série de vidéos",
                "result", "+40 % de ventes", "linkUrl", "https://atlas.test/cas")).andExpect(status().isCreated()));
        String id = created.get("id").asText();

        putJson("/api/v1/creators/me/case-studies/" + id, s.audio.accessToken(), Map.of("title", "Piraté")).andExpect(status().isNotFound());
        putJson("/api/v1/creators/me/case-studies/" + id, creator, Map.of("title", "Lancement Atlas v2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Lancement Atlas v2"));
        postJson("/api/v1/creators/me/case-studies", creator, Map.of("title", "T", "result", "x".repeat(1001)))
                .andExpect(status().isBadRequest());

        JsonNode list = enrichmentOf(s.videographerId, s.brand.accessToken()).get("caseStudies");
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("title").asText()).isEqualTo("Lancement Atlas v2");

        deleteJson("/api/v1/creators/me/case-studies/" + id, s.audio.accessToken()).andExpect(status().isNotFound());
        deleteJson("/api/v1/creators/me/case-studies/" + id, creator).andExpect(status().isNoContent());
        assertThat(enrichmentOf(s.videographerId, s.brand.accessToken()).get("caseStudies")).isEmpty();
    }

    @Test
    void successRateResponseTimeAndBadgesComeFromTheBookingsNotFromTheCreator() throws Exception {
        Scenario s = scenario();
        JsonNode before = enrichmentOf(s.videographerId, s.brand.accessToken());
        assertThat(before.get("stats").get("completedBookings").asInt()).isZero();
        assertThat(before.get("stats").path("successPercent").isMissingNode() || before.get("stats").get("successPercent").isNull()).isTrue();
        assertThat(texts(before.get("badges"))).containsExactly("VERIFIED");

        acceptAllAndConfirm(s);
        UUID booking = UUID.fromString(s.bookingId);
        // la réponse du créateur a pris 2 heures ; la réservation est terminée
        jdbc.update("UPDATE booking_members SET responded_at = created_at + interval '2 hours' WHERE booking_id = ? AND creator_id = ?",
                booking, s.videographerId);
        jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", booking);

        JsonNode stats = enrichmentOf(s.videographerId, s.brand.accessToken()).get("stats");
        assertThat(stats.get("completedBookings").asInt()).isEqualTo(1);
        assertThat(stats.get("finishedBookings").asInt()).isEqualTo(1);
        assertThat(stats.get("successPercent").asInt()).isEqualTo(100);
        assertThat(stats.get("respondedInvitations").asInt()).isEqualTo(1);
        assertThat(stats.get("avgResponseHours").asInt()).isEqualTo(2);

        // un litige fait baisser le taux de réussite
        jdbc.update("UPDATE bookings SET status = 'DISPUTED' WHERE id = ?", booking);
        JsonNode disputed = enrichmentOf(s.videographerId, s.brand.accessToken()).get("stats");
        assertThat(disputed.get("completedBookings").asInt()).isZero();
        assertThat(disputed.get("successPercent").asInt()).isZero();
    }
}
