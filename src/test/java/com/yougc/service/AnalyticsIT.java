package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Insights saisis, engagement, CPM, valeur média et ROI estimés, classement, rapports CSV et PDF. */
class AnalyticsIT extends AbstractUgcTest {

    private static Map<String, Object> metrics(long views, long likes, long comments, long shares, long saves) {
        return Map.of("postUrl", "https://www.tiktok.com/@creator/video/123", "views", views, "likes", likes, "comments", comments,
                "shares", shares, "saves", saves);
    }

    private String insightsUrl(Participant p) {
        return "/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/insights";
    }

    /** 3 créateurs à 200 € : p0 et p1 ont livré (payés), p2 n'a rien livré. */
    private record Scenario3(FundedCampaign f, Participant p0, Participant p1, Participant p2) {
    }

    private Scenario3 publishedCampaign() throws Exception {
        FundedCampaign f = fundedCampaign(3, 200, false);
        Participant p0 = f.participants().get(0);
        Participant p1 = f.participants().get(1);
        Participant p2 = f.participants().get(2);
        approveContent(f.brand(), deliver(p0, "FINAL")).andExpect(status().isOk());
        approveContent(f.brand(), deliver(p1, "FINAL")).andExpect(status().isOk());
        return new Scenario3(f, p0, p1, p2);
    }

    @Test
    void creatorsEnterTheirNumbersOnceTheContentIsApproved() throws Exception {
        Scenario3 s = publishedCampaign();

        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(10_000, 500, 100, 50, 50)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.engagementRate").value(0.07)).andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.views").value(10_000));
        // la marque peut aussi saisir (relevé fait à la main)
        postJson(insightsUrl(s.p1()), s.f().brand().accessToken(), metrics(20_000, 600, 100, 50, 50)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.engagementRate").value(0.04));

        // pas de chiffres avant l'approbation du contenu ; ni de saisie par un tiers
        postJson(insightsUrl(s.p2()), s.p2().account().accessToken(), metrics(1, 0, 0, 0, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_PUBLISHED"));
        postJson(insightsUrl(s.p0()), s.p1().account().accessToken(), metrics(1, 0, 0, 0, 0)).andExpect(status().isNotFound());
        postJson(insightsUrl(s.p0()), registerBrand("Other").accessToken(), metrics(1, 0, 0, 0, 0)).andExpect(status().isNotFound());
        postJson(insightsUrl(s.p0()), adminAccount().accessToken(), metrics(1, 0, 0, 0, 0)).andExpect(status().isForbidden());
    }

    @Test
    void insightsAreValidated() throws Exception {
        Scenario3 s = publishedCampaign();
        String url = insightsUrl(s.p0());
        String token = s.p0().account().accessToken();

        postJson(url, token, metrics(100, 80, 30, 0, 0)).andExpect(status().isUnprocessableEntity()) // 110 interactions pour 100 vues
                .andExpect(jsonPath("$.code").value("INCONSISTENT_METRICS"));
        postJson(url, token, Map.of("postUrl", "javascript:alert(1)", "views", 10)).andExpect(status().isBadRequest());
        postJson(url, token, Map.of("postUrl", "https://x.com/p", "views", -1)).andExpect(status().isBadRequest());
        postJson(url, token, Map.of("postUrl", "https://x.com/p")).andExpect(status().isBadRequest());
        postJson(url, token, Map.of("postUrl", " ", "views", 10)).andExpect(status().isBadRequest());
        postJson(url, token, Map.of("postUrl", "https://x.com/p", "views", 10, "likes", -5)).andExpect(status().isBadRequest());
        postJson(url, token, Map.of("postUrl", "https://x.com/p", "views", 0)).andExpect(status().isCreated()) // zéro vue : engagement 0
                .andExpect(jsonPath("$.engagementRate").value(0.0));
        postJson(url, null, metrics(1, 0, 0, 0, 0)).andExpect(status().isUnauthorized());
    }

    @Test
    void campaignIndicatorsRankCreatorsAndEstimateTheRoi() throws Exception {
        Scenario3 s = publishedCampaign();
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(10_000, 500, 100, 50, 50)).andExpect(status().isCreated());
        postJson(insightsUrl(s.p1()), s.p1().account().accessToken(), metrics(20_000, 600, 100, 50, 50)).andExpect(status().isCreated());

        JsonNode d = body(getJson("/api/v1/ugc/campaigns/" + s.f().id() + "/insights", s.f().brand().accessToken()).andExpect(status().isOk()));
        assertThat(d.get("creatorsTotal").asInt()).isEqualTo(3);
        assertThat(d.get("creatorsReporting").asInt()).isEqualTo(2);
        assertThat(d.get("views").asLong()).isEqualTo(30_000);
        assertThat(d.get("engagementRate").decimalValue()).isEqualByComparingTo("0.0500"); // 1 500 interactions / 30 000 vues
        assertThat(d.get("reportedSpend").decimalValue()).isEqualByComparingTo("400"); // p0 + p1 : p2 n'a pas publié
        assertThat(d.get("cpm").decimalValue()).isEqualByComparingTo("13.33");
        assertThat(d.get("benchmarkCpm").decimalValue()).isEqualByComparingTo("8");
        assertThat(d.get("estimatedMediaValue").decimalValue()).isEqualByComparingTo("240.00"); // 30 000 / 1 000 × 8 €
        assertThat(d.get("roi").decimalValue()).isEqualByComparingTo("-0.4000"); // (240 − 400) / 400
        assertThat(d.get("reachAchievedPercent").decimalValue()).isEqualByComparingTo("50.00"); // 30 000 vues sur 60 000 visées

        JsonNode ranking = d.get("ranking");
        assertThat(ranking).hasSize(3);
        assertThat(ranking.get(0).get("campaignCreatorId").asText()).isEqualTo(s.p0().campaignCreatorId()); // 7 % > 4 %
        assertThat(ranking.get(0).get("rank").asInt()).isEqualTo(1);
        assertThat(ranking.get(0).get("cpm").decimalValue()).isEqualByComparingTo("20.00"); // 200 € pour 10 000 vues
        assertThat(ranking.get(1).get("campaignCreatorId").asText()).isEqualTo(s.p1().campaignCreatorId());
        assertThat(ranking.get(2).has("rank")).isFalse(); // p2 : aucun chiffre, classé en dernier sans rang
        assertThat(ranking.get(2).has("views")).isFalse();

        // le CPM de référence est un paramètre : modifié par l'admin, le ROI suit
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ugc_benchmark_cpm'");
        try {
            JsonNode richer = body(getJson("/api/v1/ugc/campaigns/" + s.f().id() + "/insights", s.f().brand().accessToken()));
            assertThat(richer.get("estimatedMediaValue").decimalValue()).isEqualByComparingTo("600.00");
            assertThat(richer.get("roi").decimalValue()).isEqualByComparingTo("0.5000");
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '8' WHERE key = 'ugc_benchmark_cpm'");
        }
    }

    @Test
    void theLatestSnapshotCountsAndTheHistoryIsKept() throws Exception {
        Scenario3 s = publishedCampaign();
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(1_000, 50, 10, 5, 5)).andExpect(status().isCreated());
        clock.advance(java.time.Duration.ofDays(2));
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(9_000, 450, 90, 45, 45)).andExpect(status().isCreated());

        JsonNode d = body(getJson("/api/v1/ugc/campaigns/" + s.f().id() + "/insights", s.f().brand().accessToken()));
        assertThat(d.get("views").asLong()).isEqualTo(9_000); // le plus récent fait foi : pas de cumul
        JsonNode history = body(getJson(insightsUrl(s.p0()), s.p0().account().accessToken()).andExpect(status().isOk()));
        assertThat(history).hasSize(2);
        assertThat(history.get(0).get("views").asLong()).isEqualTo(1_000); // le plus ancien d'abord
        getJson(insightsUrl(s.p0()), s.p1().account().accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void observedEngagementFeedsTheCreatorsPerformanceScore() throws Exception {
        Scenario3 s = publishedCampaign();
        // fixtures : engagement déclaré 5 %, note 4,5/5 => performance = 0,05/0,10 × 70 + 4,5/5 × 30 = 62
        assertThat(jdbc.queryForObject("SELECT performance_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, s.p0().creatorId()))
                .isEqualByComparingTo("62.00");
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(10_000, 500, 100, 50, 50)).andExpect(status().isCreated());
        // engagement observé 7 % => 0,07/0,10 × 70 + 27 = 76
        assertThat(jdbc.queryForObject("SELECT performance_score FROM ugc_creator_profiles WHERE creator_id = ?", BigDecimal.class, s.p0().creatorId()))
                .isEqualByComparingTo("76.00");
    }

    @Test
    void insightsOfACampaignAreOnlyForItsBrandAndAdmins() throws Exception {
        Scenario3 s = publishedCampaign();
        String url = "/api/v1/ugc/campaigns/" + s.f().id() + "/insights";
        getJson(url, registerBrand("Spy").accessToken()).andExpect(status().isNotFound());
        getJson(url, s.p0().account().accessToken()).andExpect(status().isForbidden());
        getJson(url, adminAccount().accessToken()).andExpect(status().isOk());
        getJson(url, null).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ rapports

    @Test
    void theCsvReportListsEveryCreatorAndTheTotals() throws Exception {
        Scenario3 s = publishedCampaign();
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(10_000, 500, 100, 50, 50)).andExpect(status().isCreated());
        postJson(insightsUrl(s.p1()), s.p1().account().accessToken(), metrics(20_000, 600, 100, 50, 50)).andExpect(status().isCreated());
        // un nom de créateur qui ressemble à une formule ne doit jamais s'exécuter dans un tableur
        jdbc.update("UPDATE creators SET display_name = '=HYPERLINK(\"http://evil\",\"x\")' WHERE id = ?", s.p0().creatorId());

        byte[] csv = getJson("/api/v1/ugc/campaigns/" + s.f().id() + "/report?format=csv", s.f().brand().accessToken())
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment; filename=\"campaign-report-" + s.f().id() + ".csv\"")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        String[] lines = new String(csv, StandardCharsets.UTF_8).split("\r\n");
        assertThat(lines).hasSize(5); // en-tête + 3 créateurs + total
        assertThat(lines[0]).startsWith("rank,creator,status,price,views");
        assertThat(lines[1]).startsWith("1,\"'=HYPERLINK(").doesNotStartWith("1,=");
        assertThat(lines[1]).contains(",10000,500,100,50,50,0.0700,20.00,");
        assertThat(lines[3]).startsWith(",").contains(",ACCEPTED,"); // p2 : sans chiffres, sans rang
        assertThat(lines[4]).startsWith("TOTAL,2/3 reporting").contains(",400.00,30000,1100,200,100,100,0.0500,13.33,");
    }

    @Test
    void thePdfReportIsAReadableDocument() throws Exception {
        Scenario3 s = publishedCampaign();
        postJson(insightsUrl(s.p0()), s.p0().account().accessToken(), metrics(10_000, 500, 100, 50, 50)).andExpect(status().isCreated());

        byte[] pdf = getJson("/api/v1/ugc/campaigns/" + s.f().id() + "/report?format=PDF", s.f().brand().accessToken())
                .andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        PdfReader reader = new PdfReader(pdf);
        String text = new PdfTextExtractor(reader).getTextFromPage(1);
        assertThat(text).contains("Rapport de campagne").contains("Lancement").contains("Classement des créateurs")
                .contains("Taux d'engagement").contains("ROI");
        assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
        reader.close();
    }

    @Test
    void theReportRequiresAKnownFormatAndTheOwningBrand() throws Exception {
        Scenario3 s = publishedCampaign();
        String base = "/api/v1/ugc/campaigns/" + s.f().id() + "/report";
        getJson(base + "?format=xlsx", s.f().brand().accessToken()).andExpect(status().isBadRequest());
        getJson(base, s.f().brand().accessToken()).andExpect(status().isBadRequest());
        getJson(base + "?format=csv", registerBrand("Thief").accessToken()).andExpect(status().isNotFound());
        getJson(base + "?format=csv", s.p0().account().accessToken()).andExpect(status().isForbidden());
        getJson(base + "?format=csv", adminAccount().accessToken()).andExpect(status().isOk());
        getJson("/api/v1/ugc/campaigns/" + UUID.randomUUID() + "/report?format=csv", s.f().brand().accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void aCampaignWithoutNumbersStillProducesAReport() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        JsonNode d = body(getJson("/api/v1/ugc/campaigns/" + f.id() + "/insights", f.brand().accessToken()).andExpect(status().isOk()));
        assertThat(d.get("creatorsReporting").asInt()).isZero();
        assertThat(d.get("views").asLong()).isZero();
        assertThat(d.has("cpm")).isFalse();
        assertThat(d.has("roi")).isFalse();
        getJson("/api/v1/ugc/campaigns/" + f.id() + "/report?format=csv", f.brand().accessToken()).andExpect(status().isOk());
        getJson("/api/v1/ugc/campaigns/" + f.id() + "/report?format=pdf", f.brand().accessToken()).andExpect(status().isOk());
    }
}
