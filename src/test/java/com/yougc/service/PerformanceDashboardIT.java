package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tableaux de bord de performance : dépenses, historique, avis, comparaison des campagnes, accès réservés. */
class PerformanceDashboardIT extends AbstractUgcTest {

    private static Map<String, Object> metrics(long views, long likes) {
        return Map.of("postUrl", "https://www.tiktok.com/@creator/video/123", "views", views, "likes", likes,
                "comments", 0, "shares", 0, "saves", 0);
    }

    private JsonNode brandPerformance(Account brand) throws Exception {
        return body(getJson("/api/v1/brands/me/performance", brand.accessToken()).andExpect(status().isOk()));
    }

    private JsonNode creatorPerformance(Account creator) throws Exception {
        return body(getJson("/api/v1/creators/me/performance", creator.accessToken()).andExpect(status().isOk()));
    }

    @Test
    void aBrandWithoutHistorySeesEmptyFiguresNotAnError() throws Exception {
        JsonNode p = brandPerformance(registerBrand("Vide"));

        assertThat(p.get("bookings").get("total").asInt()).isZero();
        assertThat(p.get("ugcCampaigns").asInt()).isZero();
        assertThat(p.get("spend")).isEmpty();
        assertThat(p.get("monthly")).isEmpty();
        assertThat(p.get("campaigns")).isEmpty();
        assertThat(p.get("rating").get("count").asInt()).isZero();
        assertThat(p.get("rating").path("average").isMissingNode()).as("null omitted").isTrue();
        assertThat(p.path("averageRoi").isMissingNode()).isTrue();
    }

    @Test
    void theBrandComparesItsCampaignsWithTheFiguresOfTheCampaignScreen() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        approveContent(f.brand(), deliver(p0, "FINAL")).andExpect(status().isOk());
        approveContent(f.brand(), deliver(p1, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/insights", p0.account().accessToken(), metrics(10_000, 500))
                .andExpect(status().isCreated());
        postJson("/api/v1/ugc/campaign-creators/" + p1.campaignCreatorId() + "/insights", p1.account().accessToken(), metrics(20_000, 600))
                .andExpect(status().isCreated());

        JsonNode detail = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/insights", f.brand().accessToken()).andExpect(status().isOk()));
        JsonNode p = brandPerformance(f.brand());

        assertThat(p.get("ugcCampaigns").asInt()).isEqualTo(1);
        JsonNode row = p.get("campaigns").get(0);
        assertThat(row.get("campaignId").asText()).isEqualTo(f.id());
        assertThat(row.get("views").asLong()).isEqualTo(30_000);
        assertThat(row.get("creatorsReporting").asInt()).isEqualTo(2);
        // mêmes chiffres que l'écran de statistiques de la campagne : jamais recalculés ailleurs
        assertThat(row.get("roi").decimalValue()).isEqualByComparingTo(detail.get("roi").decimalValue());
        assertThat(row.get("cpm").decimalValue()).isEqualByComparingTo(detail.get("cpm").decimalValue());
        assertThat(row.get("engagementRate").decimalValue()).isEqualByComparingTo(detail.get("engagementRate").decimalValue());
        assertThat(p.get("averageRoi").decimalValue()).isEqualByComparingTo(detail.get("roi").decimalValue());

        // l'argent engagé de la campagne figure dans la dépense et dans le mois courant
        assertThat(p.get("spend")).isNotEmpty();
        assertThat(p.get("monthly").get(0).get("month").asText()).isEqualTo(YearMonth.now(ZoneOffset.UTC).toString());
        assertThat(p.get("monthly").get(0).get("count").asInt()).isEqualTo(1);
    }

    @Test
    void aCreatorSeesItsNetEarningsAndTheResultsOfItsContent() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        Participant p0 = f.participants().get(0);
        approveContent(f.brand(), deliver(p0, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p0.campaignCreatorId() + "/insights", p0.account().accessToken(), metrics(10_000, 700))
                .andExpect(status().isCreated());

        JsonNode p = creatorPerformance(p0.account());

        assertThat(p.get("ugcCampaignsDone").asInt()).isEqualTo(1);
        assertThat(p.get("ugcViews").asLong()).isEqualTo(10_000);
        assertThat(p.get("ugcEngagementRate").decimalValue()).isEqualByComparingTo("0.07");
        assertThat(p.get("net")).hasSize(1);
        assertThat(p.get("net").get(0).get("amount").decimalValue().signum()).isPositive();
        assertThat(p.get("monthly")).hasSize(1);
        assertThat(p.get("monthly").get(0).get("month").asText()).isEqualTo(YearMonth.now(ZoneOffset.UTC).toString());
        assertThat(p.get("rating").get("count").asInt()).isZero();

        // un créateur dont le contenu n'a pas été payé ne voit rien de versé
        JsonNode other = creatorPerformance(f.participants().get(2).account());
        assertThat(other.get("net")).isEmpty();
        assertThat(other.path("ugcEngagementRate").isMissingNode()).isTrue();
    }

    @Test
    void reviewsReceivedFeedTheRating() throws Exception {
        Scenario s = scenario();
        everyoneAccepts(s);
        jdbc.update("INSERT INTO reviews (booking_id, reviewer_id, reviewee_id, rating, comment) VALUES (?, ?, ?, 5, 'Top')",
                UUID.fromString(s.bookingId), s.brand.userId(), s.videographer.userId());
        jdbc.update("INSERT INTO reviews (booking_id, reviewer_id, reviewee_id, rating, comment) VALUES (?, ?, ?, 4, 'Bien')",
                UUID.fromString(s.bookingId), s.audio.userId(), s.videographer.userId());

        JsonNode p = creatorPerformance(s.videographer);

        assertThat(p.get("rating").get("count").asInt()).isEqualTo(2);
        assertThat(p.get("rating").get("average").decimalValue()).isEqualByComparingTo("4.5");
        assertThat(p.get("bookings").get("total").asInt()).isEqualTo(1);
    }

    @Test
    void eachDashboardIsReservedToItsRole() throws Exception {
        Account brand = registerBrand("Atlas");
        Account creator = registerCreator("Lina", "VIDEOGRAPHER");

        getJson("/api/v1/brands/me/performance", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/performance", brand.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/brands/me/performance", adminAccount().accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/brands/me/performance", null).andExpect(status().isUnauthorized());
        getJson("/api/v1/creators/me/performance", null).andExpect(status().isUnauthorized());
    }
}
