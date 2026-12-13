package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accueil de la marque : ce qui l'attend, séquestre, campagne en cours, meilleur contenu, accès réservés. */
class BrandHomeIT extends AbstractUgcTest {

    private JsonNode home(Account brand) throws Exception {
        return body(getJson("/api/v1/brands/me/home", brand.accessToken()).andExpect(status().isOk()));
    }

    private UUID brandIdOf(Account brand) {
        return jdbc.queryForObject("SELECT id FROM brands WHERE user_id = ?", UUID.class, brand.userId());
    }

    private static Map<String, Object> metrics(long views, long likes) {
        return Map.of("postUrl", "https://www.tiktok.com/@creator/video/123", "views", views, "likes", likes,
                "comments", 0, "shares", 0, "saves", 0);
    }

    @Test
    void aBrandWithoutHistorySeesZerosNotAnError() throws Exception {
        JsonNode h = home(registerBrand("Vide"));

        JsonNode todo = h.get("todo");
        for (String key : new String[]{"deliveriesToReview", "contentsToReview", "applicationsToReview", "quotesOffered",
                "bookingsToPay", "contractsToSign", "meetingsNext24h"}) {
            assertThat(todo.get(key).asLong()).as(key).isZero();
        }
        assertThat(h.get("escrow")).isEmpty();
        assertThat(h.get("escrowPayments").asInt()).isZero();
        assertThat(h.path("nextDeadline").isMissingNode()).as("null omitted").isTrue();
        assertThat(h.path("liveCampaign").isMissingNode()).isTrue();
        assertThat(h.path("bestContent").isMissingNode()).isTrue();
    }

    @Test
    void aBookingIsToPayOnlyOnceEveryoneAcceptedThenItsMoneyIsInEscrow() throws Exception {
        Scenario s = scenario();
        assertThat(home(s.brand).get("todo").get("bookingsToPay").asInt()).as("members still invited").isZero();

        everyoneAccepts(s);
        assertThat(home(s.brand).get("todo").get("bookingsToPay").asInt()).isEqualTo(1);
        assertThat(home(s.brand).get("escrow")).isEmpty();

        String piId = pay(s, "pay-" + UUID.randomUUID()).get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), piId, 80_000)).andExpect(status().isOk());

        JsonNode h = home(s.brand);
        assertThat(h.get("todo").get("bookingsToPay").asInt()).as("already paid").isZero();
        assertThat(h.get("escrowPayments").asInt()).isEqualTo(1);
        assertThat(h.get("escrow")).hasSize(1);
        assertThat(h.get("escrow").get(0).get("currency").asText()).isEqualTo("EUR");
        // le montant protégé est la somme des parts encore en séquestre, comme l'écran de paiement
        JsonNode pay = payment(s.brand, s.bookingId);
        assertThat(h.get("escrow").get(0).get("amount").decimalValue()).isEqualByComparingTo(pay.get("escrowBalance").decimalValue());
    }

    @Test
    void theCampaignInProgressShowsItsProgressBudgetAlertAndBestContent() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);

        String first = deliver(p0, "FINAL");
        JsonNode h = home(f.brand());
        assertThat(h.get("todo").get("contentsToReview").asInt()).isEqualTo(1);
        JsonNode live = h.get("liveCampaign");
        assertThat(live.get("id").asText()).isEqualTo(f.id());
        assertThat(live.get("creatorsExpected").asInt()).isEqualTo(3);
        assertThat(live.get("creatorsDelivered").asInt()).isZero();
        // budget = 120 % de la somme des prix : 3 × 200 engagés sur 720, soit 83 % → alerte
        assertThat(live.get("committedPercent").asInt()).isEqualTo(83);
        assertThat(live.get("budgetAlert").asBoolean()).isTrue();
        assertThat(live.path("roi").isMissingNode()).as("no measure yet").isTrue();
        assertThat(h.path("bestContent").isMissingNode()).isTrue();

        approveContent(f.brand(), first).andExpect(status().isOk());
        approveContent(f.brand(), deliver(p1, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/insights", p0.account().accessToken(), metrics(10_000, 500))
                .andExpect(status().isCreated());
        postJson("/api/v1/ugc/campaign-creators/" + p1.campaignCreatorId() + "/insights", p1.account().accessToken(), metrics(20_000, 600))
                .andExpect(status().isCreated());

        JsonNode after = home(f.brand());
        JsonNode detail = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/insights", f.brand().accessToken()).andExpect(status().isOk()));
        JsonNode liveAfter = after.get("liveCampaign");
        assertThat(after.get("todo").get("contentsToReview").asInt()).isZero();
        assertThat(liveAfter.get("views").asLong()).isEqualTo(30_000);
        // mêmes chiffres que l'écran de statistiques de la campagne
        assertThat(liveAfter.get("roi").decimalValue()).isEqualByComparingTo(detail.get("roi").decimalValue());
        assertThat(liveAfter.get("engagementRate").decimalValue()).isEqualByComparingTo(detail.get("engagementRate").decimalValue());

        JsonNode best = after.get("bestContent");
        assertThat(best.get("campaignId").asText()).isEqualTo(f.id());
        assertThat(best.get("campaignCreatorId").asText()).isEqualTo(p1.campaignCreatorId());
        assertThat(best.get("views").asLong()).isEqualTo(20_000);
        assertThat(best.get("thumbnailUrl").asText()).as("clean approved image").isNotBlank();
    }

    @Test
    void aContentThatIsNotCleanHasNoThumbnail() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        Participant p0 = f.participants().get(0);
        approveContent(f.brand(), deliver(p0, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/insights", p0.account().accessToken(), metrics(10_000, 500))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE files SET scan_status = 'INFECTED' WHERE storage_key IN (SELECT storage_key FROM ugc_deliverables WHERE campaign_creator_id = ?)",
                UUID.fromString(p0.campaignCreatorId()));

        JsonNode best = home(f.brand()).get("bestContent");

        assertThat(best.get("views").asLong()).isEqualTo(10_000);
        assertThat(best.path("thumbnailUrl").isMissingNode()).isTrue();
    }

    @Test
    void applicationsQuotesContractsAndMeetingsAreCountedAndTheNextDeadlineIsTheMeeting() throws Exception {
        Scenario s = scenario();
        UUID brandId = brandIdOf(s.brand);
        UUID creator = s.videographerId;

        UUID job = jdbc.queryForObject("INSERT INTO job_posts (brand_id, title, description) VALUES (?, 'Mission', 'Texte') RETURNING id",
                UUID.class, brandId);
        jdbc.update("INSERT INTO job_applications (job_id, creator_id, price, delivery_days, message) VALUES (?, ?, 100, 5, 'Bonjour')", job, creator);
        // une mission fermée ne demande plus rien
        UUID closed = jdbc.queryForObject("INSERT INTO job_posts (brand_id, title, description, status) VALUES (?, 'Fermée', 'Texte', 'CLOSED') RETURNING id",
                UUID.class, brandId);
        jdbc.update("INSERT INTO job_applications (job_id, creator_id, price, delivery_days, message) VALUES (?, ?, 100, 5, 'Bonjour')", closed, creator);

        Timestamp inTwoDays = Timestamp.from(clock.instant().plus(2, ChronoUnit.DAYS));
        Timestamp yesterday = Timestamp.from(clock.instant().minus(1, ChronoUnit.DAYS));
        jdbc.update("INSERT INTO quotes (brand_id, creator_id, title, description, status, price, delivery_days, offer_expires_at) "
                + "VALUES (?, ?, 'Devis', 'Texte', 'OFFERED', 100, 5, ?)", brandId, creator, inTwoDays);
        jdbc.update("INSERT INTO quotes (brand_id, creator_id, title, description, status, price, delivery_days, offer_expires_at) "
                + "VALUES (?, ?, 'Périmé', 'Texte', 'OFFERED', 100, 5, ?)", brandId, creator, yesterday);

        jdbc.update("INSERT INTO booking_contracts (booking_id, creator_id, language, title, body, perpetual, fee, currency, created_by) "
                + "VALUES (?, ?, 'fr', 'Contrat', 'Texte', TRUE, 100, 'EUR', ?)", UUID.fromString(s.bookingId), creator, s.brand.userId());

        Timestamp soon = Timestamp.from(clock.instant().plus(2, ChronoUnit.HOURS));
        Timestamp later = Timestamp.from(clock.instant().plus(3, ChronoUnit.DAYS));
        jdbc.update("INSERT INTO project_meetings (booking_id, organizer_user_id, title, starts_at, duration_minutes, meeting_url) "
                + "VALUES (?, ?, 'Point', ?, 30, 'https://meet.example/a')", UUID.fromString(s.bookingId), s.brand.userId(), soon);
        jdbc.update("INSERT INTO project_meetings (booking_id, organizer_user_id, title, starts_at, duration_minutes, meeting_url) "
                + "VALUES (?, ?, 'Plus tard', ?, 30, 'https://meet.example/b')", UUID.fromString(s.bookingId), s.brand.userId(), later);

        JsonNode h = home(s.brand);

        JsonNode todo = h.get("todo");
        assertThat(todo.get("applicationsToReview").asInt()).as("only the open job").isEqualTo(1);
        assertThat(todo.get("quotesOffered").asInt()).as("an expired offer is not counted").isEqualTo(1);
        assertThat(todo.get("contractsToSign").asInt()).isEqualTo(1);
        assertThat(todo.get("meetingsNext24h").asInt()).isEqualTo(1);
        JsonNode next = h.get("nextDeadline");
        assertThat(next.get("kind").asText()).isEqualTo("MEETING");
        assertThat(next.get("title").asText()).isEqualTo("Point");
        assertThat(next.get("bookingId").asText()).isEqualTo(s.bookingId);
    }

    @Test
    void aBrandNeverSeesTheNumbersOfAnotherBrand() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        assertThat(home(s.brand).get("todo").get("bookingsToPay").asInt()).isEqualTo(1);

        JsonNode other = home(registerBrand("Autre"));

        assertThat(other.get("todo").get("bookingsToPay").asInt()).isZero();
        assertThat(other.get("escrow")).isEmpty();
    }

    @Test
    void theHomeIsReservedToBrands() throws Exception {
        Account creator = registerCreator("Lina", "VIDEOGRAPHER");

        getJson("/api/v1/brands/me/home", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/brands/me/home", null).andExpect(status().isUnauthorized());
    }
}
