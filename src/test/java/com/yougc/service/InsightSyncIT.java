package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Relevé automatique des statistiques des publications contre de faux réseaux (WireMock) : YouTube (clé de plateforme), TikTok
 * et Instagram (jeton du créateur). Rien n'est vérifié contre les vrais réseaux.
 */
@TestPropertySource(properties = {"yougc.insights.enabled=true", "yougc.insights.youtube-data-key=yt-platform-key"})
class InsightSyncIT extends AbstractUgcTest {

    private static final String TIKTOK_POST = "https://www.tiktok.com/@creator/video/7301234567890123456";
    private static final String INSTAGRAM_POST = "https://www.instagram.com/p/BBB/";
    private static final String YOUTUBE_POST = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";

    @DynamicPropertySource
    static void networks(DynamicPropertyRegistry registry) {
        registry.add("yougc.insights.youtube-api-base", WIREMOCK::baseUrl);
        registry.add("yougc.insights.tiktok-api-base", WIREMOCK::baseUrl);
        registry.add("yougc.insights.instagram-api-base", () -> WIREMOCK.baseUrl() + "/ig");
    }

    @Autowired
    private InsightSyncService sync;

    @org.junit.jupiter.api.BeforeEach
    void isolateFromOtherTests() {
        jdbc.update("DELETE FROM ugc_insights"); // la synchronisation parcourt TOUTES les publications suivies de la base partagée
    }

    /** Une campagne dont le premier créateur est payé et a saisi à la main sa première statistique. */
    private record Published(FundedCampaign f, Participant p) {
    }

    private Published published(String postUrl) throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        approveContent(f.brand(), deliver(p, "FINAL")).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/insights", p.account().accessToken(),
                Map.of("postUrl", postUrl, "views", 1000, "likes", 50, "comments", 5, "shares", 1, "saves", 1)).andExpect(status().isCreated());
        return new Published(f, p);
    }

    private void connect(Account creator, String platform, String token) throws Exception {
        putJson("/api/v1/creators/me/social-connections/" + platform, creator.accessToken(), Map.of("accessToken", token))
                .andExpect(status().isOk());
    }

    private Map<String, Object> latest(Participant p) {
        return jdbc.queryForMap("SELECT views, likes, comments, shares, saves, source FROM ugc_insights WHERE campaign_creator_id = ?::uuid "
                + "ORDER BY fetched_at DESC, id DESC LIMIT 1", p.campaignCreatorId());
    }

    private long snapshots(Participant p) {
        return jdbc.queryForObject("SELECT count(*) FROM ugc_insights WHERE campaign_creator_id = ?::uuid", Long.class, p.campaignCreatorId());
    }

    private void stubYoutube(String json) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/youtube/v3/videos")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody(json)));
    }

    // ------------------------------------------------------------------ YouTube

    @Test
    void youtubeStatisticsAreReadWithThePlatformKeyAndNoCreatorToken() throws Exception {
        Published s = published(YOUTUBE_POST);
        stubYoutube("{\"items\":[{\"statistics\":{\"viewCount\":\"50000\",\"likeCount\":\"2500\",\"commentCount\":\"300\"}}]}");
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isEqualTo(1);

        assertThat(latest(s.p())).containsEntry("source", "API").containsEntry("views", 50_000L).containsEntry("likes", 2_500L)
                .containsEntry("comments", 300L).containsEntry("shares", 0L).containsEntry("saves", 0L);
        var request = WIREMOCK.findAll(getRequestedFor(urlPathEqualTo("/youtube/v3/videos"))).get(0);
        assertThat(request.queryParameter("id").firstValue()).isEqualTo("dQw4w9WgXcQ");
        assertThat(request.queryParameter("key").firstValue()).isEqualTo("yt-platform-key");
        assertThat(request.getHeader("Authorization")).isNull(); // aucun jeton de créateur n'est envoyé à YouTube
        // le relevé automatique alimente les scores comme une saisie manuelle
        assertThat(snapshots(s.p())).isEqualTo(2L);
    }

    @Test
    void aDeletedVideoIsSkippedWithoutError() throws Exception {
        Published s = published(YOUTUBE_POST);
        stubYoutube("{\"items\":[]}");
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();
        assertThat(snapshots(s.p())).isEqualTo(1L);
    }

    // ------------------------------------------------------------------ TikTok

    @Test
    void tiktokStatisticsUseTheCreatorsOwnToken() throws Exception {
        Published s = published(TIKTOK_POST);
        connect(s.p().account(), "TIKTOK", "tt-creator-token");
        WIREMOCK.stubFor(post(urlPathEqualTo("/v2/video/query/")).withHeader("Authorization", equalTo("Bearer tt-creator-token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(
                        "{\"data\":{\"videos\":[{\"id\":\"7301234567890123456\",\"view_count\":80000,\"like_count\":4000,"
                                + "\"comment_count\":200,\"share_count\":150}]},\"error\":{\"code\":\"ok\"}}")));
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isEqualTo(1);

        assertThat(latest(s.p())).containsEntry("source", "API").containsEntry("views", 80_000L).containsEntry("likes", 4_000L)
                .containsEntry("comments", 200L).containsEntry("shares", 150L).containsEntry("saves", 0L);
        JsonNode sent = jsonBodyOf(WIREMOCK.findAll(postRequestedFor(urlPathEqualTo("/v2/video/query/"))).get(0).getBodyAsString());
        assertThat(sent.get("filters").get("video_ids").get(0).asText()).isEqualTo("7301234567890123456");
        assertThat(body(getJson("/api/v1/creators/me/social-connections", s.p().account().accessToken()).andExpect(status().isOk())).get(0)
                .get("lastSyncedAt").isNull()).isFalse();
    }

    @Test
    void withoutAConnectionTiktokIsSkippedAndNothingIsCalled() throws Exception {
        Published s = published(TIKTOK_POST);
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();
        assertThat(WIREMOCK.findAll(postRequestedFor(urlPathEqualTo("/v2/video/query/")))).isEmpty();
        assertThat(snapshots(s.p())).isEqualTo(1L);
    }

    @Test
    void aRefusedTokenExpiresTheConnectionAndWarnsTheCreatorOnce() throws Exception {
        Published s = published(TIKTOK_POST);
        connect(s.p().account(), "TIKTOK", "tt-revoked");
        WIREMOCK.stubFor(post(urlPathEqualTo("/v2/video/query/")).willReturn(aResponse().withStatus(401).withBody("{}")));
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();
        assertThat(sync.syncAll()).isZero(); // la connexion est expirée : plus aucun appel

        getJson("/api/v1/creators/me/social-connections", s.p().account().accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("EXPIRED"));
        assertThat(WIREMOCK.findAll(postRequestedFor(urlPathEqualTo("/v2/video/query/")))).hasSize(1);
        assertThat(countOf(notificationTypes(s.p().account()), "SOCIAL_CONNECTION_EXPIRED")).isEqualTo(1);

        // le créateur se reconnecte : la connexion redevient active
        connect(s.p().account(), "TIKTOK", "tt-new-token");
        getJson("/api/v1/creators/me/social-connections", s.p().account().accessToken()).andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }

    // ------------------------------------------------------------------ Instagram

    @Test
    void instagramFindsThePostAcrossPagesThenReadsItsInsights() throws Exception {
        Published s = published(INSTAGRAM_POST + "?utm_source=ig");
        connect(s.p().account(), "INSTAGRAM", "ig-creator-token");
        WIREMOCK.stubFor(get(urlPathEqualTo("/ig/me/media")).withQueryParam("limit", equalTo("50")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"data\":[{\"id\":\"m1\",\"permalink\":\"https://www.instagram.com/p/AAA/\"}],"
                        + "\"paging\":{\"next\":\"" + WIREMOCK.baseUrl() + "/ig/me/media?page=2\"}}")));
        WIREMOCK.stubFor(get(urlPathEqualTo("/ig/me/media")).withQueryParam("page", equalTo("2")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"data\":[{\"id\":\"m2\",\"permalink\":\"https://www.instagram.com/p/BBB/\"}]}")));
        WIREMOCK.stubFor(get(urlPathEqualTo("/ig/m2")).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"like_count\":900,\"comments_count\":60}")));
        WIREMOCK.stubFor(get(urlPathEqualTo("/ig/m2/insights")).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"data\":[{\"name\":\"views\",\"values\":[{\"value\":12000}]},{\"name\":\"shares\",\"values\":[{\"value\":25}]},"
                        + "{\"name\":\"saved\",\"values\":[{\"value\":40}]}]}")));
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isEqualTo(1);

        assertThat(latest(s.p())).containsEntry("views", 12_000L).containsEntry("likes", 900L).containsEntry("comments", 60L)
                .containsEntry("shares", 25L).containsEntry("saves", 40L).containsEntry("source", "API");
        assertThat(WIREMOCK.findAll(getRequestedFor(urlPathEqualTo("/ig/m2"))).get(0).getHeader("Authorization")).isEqualTo("Bearer ig-creator-token");
    }

    // ------------------------------------------------------------------ cadence et cohérence

    @Test
    void aPostIsReadOncePerIntervalAndOnlyDuringTheTrackingWindow() throws Exception {
        Published s = published(YOUTUBE_POST);
        stubYoutube("{\"items\":[{\"statistics\":{\"viewCount\":\"5000\",\"likeCount\":\"100\",\"commentCount\":\"10\"}}]}");

        assertThat(sync.syncAll()).as("relevé manuel tout récent").isZero();
        clock.advance(Duration.ofHours(25));
        assertThat(sync.syncAll()).isEqualTo(1);
        assertThat(sync.syncAll()).as("déjà relevé il y a un instant").isZero();
        clock.advance(Duration.ofHours(25));
        assertThat(sync.syncAll()).isEqualTo(1);
        assertThat(snapshots(s.p())).isEqualTo(3L);

        clock.advance(Duration.ofDays(31)); // le suivi (30 jours après le premier relevé) est terminé
        assertThat(sync.syncAll()).isZero();
        assertThat(WIREMOCK.findAll(getRequestedFor(urlPathEqualTo("/youtube/v3/videos")))).hasSize(2);
    }

    @Test
    void inconsistentFiguresAreNotRecorded() throws Exception {
        Published s = published(YOUTUBE_POST);
        stubYoutube("{\"items\":[{\"statistics\":{\"viewCount\":\"100\",\"likeCount\":\"500\",\"commentCount\":\"10\"}}]}"); // plus d'interactions que de vues
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();
        assertThat(snapshots(s.p())).isEqualTo(1L);
    }

    @Test
    void aNetworkOutageNeverBreaksTheJobNorTheConnection() throws Exception {
        Published s = published(TIKTOK_POST);
        connect(s.p().account(), "TIKTOK", "tt-ok");
        WIREMOCK.stubFor(post(urlPathEqualTo("/v2/video/query/")).willReturn(aResponse().withStatus(503)));
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();

        getJson("/api/v1/creators/me/social-connections", s.p().account().accessToken()).andExpect(jsonPath("$[0].status").value("ACTIVE"));
        assertThat(snapshots(s.p())).isEqualTo(1L);
    }

    @Test
    void anUnsupportedAddressIsIgnored() throws Exception {
        Published s = published("https://example.com/my-video");
        clock.advance(Duration.ofHours(25));

        assertThat(sync.syncAll()).isZero();
        assertThat(snapshots(s.p())).isEqualTo(1L);
    }

    // ------------------------------------------------------------------ connexions

    @Test
    void tokensAreEncryptedAtRestNeverReturnedAndWipedOnDisconnect() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Account creator = f.participants().get(0).account();
        UUID creatorId = f.participants().get(0).creatorId();

        putJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken(),
                Map.of("accessToken", "plain-secret-token", "refreshToken", "plain-refresh", "expiresInSeconds", 3600))
                .andExpect(status().isOk()).andExpect(jsonPath("$.platform").value("TIKTOK")).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.accessToken").doesNotExist()).andExpect(jsonPath("$.refreshToken").doesNotExist());

        Map<String, Object> row = jdbc.queryForMap("SELECT access_token_enc, refresh_token_enc FROM creator_social_connections WHERE creator_id = ?", creatorId);
        assertThat(row.get("access_token_enc").toString()).doesNotContain("plain-secret-token").isNotBlank();
        assertThat(row.get("refresh_token_enc").toString()).doesNotContain("plain-refresh");
        String listed = getJson("/api/v1/creators/me/social-connections", creator.accessToken()).andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain("plain-secret-token").doesNotContain("access");

        // une seconde demande remplace la connexion (une seule par réseau)
        putJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken(), Map.of("accessToken", "another")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM creator_social_connections WHERE creator_id = ? AND deleted_at IS NULL", Long.class, creatorId)).isEqualTo(1L);

        deleteJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken()).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT access_token_enc FROM creator_social_connections WHERE creator_id = ?", String.class, creatorId)).isEmpty();
        getJson("/api/v1/creators/me/social-connections", creator.accessToken()).andExpect(jsonPath("$.length()").value(0));
        deleteJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void onlyCreatorsManageTheirConnectionsAndTheTokenIsValidated() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Account creator = f.participants().get(0).account();

        putJson("/api/v1/creators/me/social-connections/TIKTOK", f.brand().accessToken(), Map.of("accessToken", "x")).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/social-connections", f.brand().accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/creators/me/social-connections", null).andExpect(status().isUnauthorized());
        putJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken(), Map.of()).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/social-connections/TIKTOK", creator.accessToken(), Map.of("accessToken", "  ")).andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/social-connections/MYSPACE", creator.accessToken(), Map.of("accessToken", "x")).andExpect(status().isBadRequest());
    }

    private static JsonNode jsonBodyOf(String json) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
    }

}
