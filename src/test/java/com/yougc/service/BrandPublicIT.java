package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Page publique d'une marque : identité sans donnée privée, chiffres du serveur, historique des missions. */
class BrandPublicIT extends AbstractPaymentTest {

    private UUID brandIdOf(Account brand) {
        return jdbc.queryForObject("SELECT id FROM brands WHERE user_id = ?", UUID.class, brand.userId());
    }

    private String createJob(Account brand, String title) throws Exception {
        return body(postJson("/api/v1/jobs", brand.accessToken(), Map.of("title", title,
                "description", "Une vidéo de 30 secondes pour notre lancement", "requiredRole", "VIDEOGRAPHER",
                "budgetMin", 200, "budgetMax", 500, "remote", true)).andExpect(status().isCreated())).get("id").asText();
    }

    private JsonNode publicPage(UUID brandId, String token) throws Exception {
        return body(getJson("/api/v1/brands/" + brandId + "/public", token).andExpect(status().isOk()));
    }

    @Test
    void anyoneSignedInSeesThePublicIdentityButNeverPrivateTargeting() throws Exception {
        Account brand = registerBrand("Atlas");
        putJson("/api/v1/brands/me", brand.accessToken(), Map.of("companyName", "Atlas", "industry", "Mode",
                "website", "https://atlas.test", "description", "Marque de prêt-à-porter", "location", "Tunis",
                "defaultBudget", 5000, "targetGeo", Map.of("TN", 1))).andExpect(status().isOk());

        JsonNode page = publicPage(brandIdOf(brand), registerCreator("Lina", "VIDEOGRAPHER").accessToken());

        assertThat(page.get("companyName").asText()).isEqualTo("Atlas");
        assertThat(page.get("industry").asText()).isEqualTo("Mode");
        assertThat(page.get("website").asText()).isEqualTo("https://atlas.test");
        assertThat(page.get("location").asText()).isEqualTo("Tunis");
        assertThat(page.has("defaultBudget")).isFalse();
        assertThat(page.has("targetGeo")).isFalse();
        assertThat(page.get("ratingCount").asInt()).isZero();
        assertThat(page.get("stats").get("publishedJobs").asInt()).isZero();
        assertThat(page.get("stats").path("avgPaymentHours").isMissingNode()
                || page.get("stats").get("avgPaymentHours").isNull()).as("pas de délai sans paiement").isTrue();
    }

    @Test
    void anUnknownBrandIsNotFoundAndAnonymousCallersAreRefused() throws Exception {
        Account brand = registerBrand("Atlas");
        getJson("/api/v1/brands/" + UUID.randomUUID() + "/public", brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/brands/" + UUID.randomUUID() + "/jobs", brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/brands/" + brandIdOf(brand) + "/public", null).andExpect(status().isUnauthorized());
    }

    @Test
    void theRatingComesFromTheReviewsCreatorsGaveTheBrand() throws Exception {
        Scenario s = scenario();
        jdbc.update("INSERT INTO reviews (booking_id, reviewer_id, reviewee_id, rating, comment) VALUES (?, ?, ?, 5, 'Top')",
                UUID.fromString(s.bookingId), s.videographer.userId(), s.brand.userId());
        jdbc.update("INSERT INTO reviews (booking_id, reviewer_id, reviewee_id, rating, comment) VALUES (?, ?, ?, 3, 'Correct')",
                UUID.fromString(s.bookingId), s.audio.userId(), s.brand.userId());

        JsonNode page = publicPage(brandIdOf(s.brand), s.audio.accessToken());

        assertThat(page.get("ratingCount").asInt()).isEqualTo(2);
        assertThat(page.get("ratingAvg").decimalValue()).isEqualByComparingTo("4.00");
    }

    @Test
    void thePublicHistoryListsOpenAndFilledJobsOnly() throws Exception {
        Account brand = registerBrand("Atlas");
        Account creator = accountOfCreator(testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 300, 4.5));
        String open = createJob(brand, "Mission ouverte");
        String closed = createJob(brand, "Mission fermée");
        String filled = createJob(brand, "Mission pourvue");
        postJson("/api/v1/jobs/" + closed + "/close", brand.accessToken(), null).andExpect(status().isOk());
        String application = body(postJson("/api/v1/jobs/" + filled + "/applications", creator.accessToken(),
                Map.of("price", 400, "deliveryDays", 7, "message", "Je peux livrer en une semaine"))
                .andExpect(status().isCreated())).get("id").asText();
        perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + application + "/accept")
                .header("Idempotency-Key", "k-" + UUID.randomUUID()), brand.accessToken(), null).andExpect(status().isOk());

        JsonNode list = body(getJson("/api/v1/brands/" + brandIdOf(brand) + "/jobs", creator.accessToken())
                .andExpect(status().isOk())).get("content");
        var titles = StreamSupport.stream(list.spliterator(), false).map(j -> j.get("title").asText()).toList();
        assertThat(titles).containsExactlyInAnyOrder("Mission ouverte", "Mission pourvue");
        assertThat(titles).doesNotContain("Mission fermée");
        assertThat(open).isNotBlank();

        JsonNode stats = publicPage(brandIdOf(brand), creator.accessToken()).get("stats");
        assertThat(stats.get("publishedJobs").asInt()).isEqualTo(3);
        assertThat(stats.get("filledJobs").asInt()).isEqualTo(1);
    }

    @Test
    void thePaymentDelayIsMeasuredFromTheBookingToItsEscrow() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        // la réservation a été créée 6 heures avant l'encaissement
        jdbc.update("UPDATE bookings SET created_at = (SELECT paid_at FROM payments WHERE booking_id = bookings.id "
                + "AND status <> 'FAILED') - interval '6 hours' WHERE id = ?", UUID.fromString(s.bookingId));

        JsonNode stats = publicPage(brandIdOf(s.brand), s.videographer.accessToken()).get("stats");

        assertThat(stats.get("paidBookings").asInt()).isEqualTo(1);
        assertThat(stats.get("avgPaymentHours").asInt()).isEqualTo(6);
    }
}
