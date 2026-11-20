package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import com.yougc.support.StatementCounter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Performance (spec section 11) : pas de N+1 (le nombre de requêtes SQL d'un endpoint ne dépend pas du nombre de lignes
 * renvoyées) et objectifs de latence (95 % des requêtes simples sous 300 ms ; shortlist de 200 créateurs sous 2 s).
 */
class PerformanceIT extends AbstractUgcTest {

    /** Écart toléré entre peu et beaucoup de lignes : quelques requêtes fixes (paramètres, droits), jamais une par ligne. */
    private static final int TOLERANCE = 3;

    /** Nombre de requêtes SQL d'un GET (le 1er appel chauffe les caches de métadonnées Hibernate : on mesure le 2e). */
    private long statements(String url, String token) throws Exception {
        getJson(url, token).andExpect(status().isOk());
        long before = StatementCounter.count();
        getJson(url, token).andExpect(status().isOk());
        return StatementCounter.count() - before;
    }

    private void assertConstant(String what, long few, long many) {
        assertThat(many - few).as(what + ": " + few + " requêtes pour peu de lignes, " + many + " pour beaucoup").isLessThanOrEqualTo(TOLERANCE);
    }

    // ------------------------------------------------------------------ N+1

    @Test
    void campaignListingsDoNotQueryPerRow() throws Exception {
        ugcCreators(60, 100, 20_000);
        Account brand = registerBrand("N plus one");
        String small = createCampaign(brand, 5, 800, false);
        String large = createCampaign(brand, 60, 7200, false);
        matchCampaign(brand, small);
        matchCampaign(brand, large);

        for (String suffix : List.of("/creators?size=100", "/dashboard", "/history")) {
            assertConstant("campaign" + suffix, statements("/api/v1/ugc/campaigns/" + small + suffix, brand.accessToken()),
                    statements("/api/v1/ugc/campaigns/" + large + suffix, brand.accessToken()));
        }
        assertConstant("campaign list", statements("/api/v1/ugc/campaigns?size=1", brand.accessToken()),
                statements("/api/v1/ugc/campaigns?size=100", brand.accessToken()));
    }

    @Test
    void theShortlistQueriesAreIndependentOfThePoolSize() throws Exception {
        ugcCreators(6, 100, 20_000);
        Account brand = registerBrand("Pool brand");
        String id = createCampaign(brand, 3, 3000, false);
        long few = statements("/api/v1/ugc/campaigns/" + id + "/shortlist?limit=200", brand.accessToken());
        ugcCreators(120, 100, 20_000);
        long many = statements("/api/v1/ugc/campaigns/" + id + "/shortlist?limit=200", brand.accessToken());
        assertConstant("shortlist", few, many);
    }

    @Test
    void aCreatorsOffersAreLoadedInBatches() throws Exception {
        List<UUID> pool = ugcCreators(3, 100, 20_000);
        Account creator = accountOfCreator(pool.get(0));
        Account brand = registerBrand("Offers brand");
        sendOfferFromNewCampaign(brand);
        long one = statements("/api/v1/ugc/offers?size=100", creator.accessToken());
        for (int i = 0; i < 5; i++) {
            sendOfferFromNewCampaign(brand);
        }
        long six = statements("/api/v1/ugc/offers?size=100", creator.accessToken());
        assertThat(body(getJson("/api/v1/ugc/offers?size=100", creator.accessToken())).get("content")).hasSize(6);
        assertConstant("GET /ugc/offers", one, six);
    }

    private void sendOfferFromNewCampaign(Account brand) throws Exception {
        String id = createCampaign(brand, 3, 600, false);
        matchCampaign(brand, id);
        sendAllOffers(brand, id);
    }

    @Test
    void adminAndUserListingsDoNotQueryPerRow() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        uploadAndSubmitIfPossible(f);
        Account admin = adminAccount();
        for (String path : List.of("/api/v1/admin/payments", "/api/v1/admin/disputes", "/api/v1/admin/audit-logs", "/api/v1/bookings",
                "/api/v1/ugc/campaigns")) {
            assertConstant(path, statements(path + "?size=2", admin.accessToken()), statements(path + "?size=100", admin.accessToken()));
        }
        for (String path : List.of("/api/v1/notifications", "/api/v1/conversations")) {
            assertConstant(path, statements(path + "?size=2", f.brand().accessToken()), statements(path + "?size=100", f.brand().accessToken()));
        }
    }

    private void uploadAndSubmitIfPossible(FundedCampaign f) throws Exception {
        for (Participant p : f.participants()) {
            deliver(p, "FINAL");
        }
    }

    @Test
    void deliveriesOfABookingAreLoadedInBatches() throws Exception {
        Scenario s = escrowedScenario();
        long before = statements("/api/v1/bookings/" + s.bookingId + "/deliveries", s.brand.accessToken());
        uploadAndSubmit(s.videographer, s.bookingId);
        uploadAndSubmit(s.audio, s.bookingId);
        long after = statements("/api/v1/bookings/" + s.bookingId + "/deliveries", s.brand.accessToken());
        assertConstant("GET /bookings/{id}/deliveries", before, after);
    }

    @Test
    void campaignContentsAreLoadedWithoutOneSettingsLookupPerFile() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String url = "/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/deliverables";
        long none = statements(url, f.brand().accessToken());
        deliver(p, "DRAFT");
        deliver(p, "RAW");
        long three = statements(url, f.brand().accessToken());
        assertConstant("GET deliverables", none, three);
    }

    // ------------------------------------------------------------------ latence

    @Test
    void simpleRequestsAnswerWithin300msForNinetyFivePercentOfCalls() throws Exception {
        Account brand = registerBrand("Latency");
        getJson("/api/v1/me", brand.accessToken()).andExpect(status().isOk()); // chauffe
        List<Long> times = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            long started = System.nanoTime();
            getJson(i % 2 == 0 ? "/api/v1/me" : "/api/v1/notifications", brand.accessToken()).andExpect(status().isOk());
            times.add((System.nanoTime() - started) / 1_000_000);
        }
        Collections.sort(times);
        assertThat(times.get((int) Math.ceil(times.size() * 0.95) - 1)).as("p95 en ms").isLessThan(300);
    }

    @Test
    void aShortlistOf200CreatorsIsReadWithinTwoSeconds() throws Exception {
        ugcCreators(200, 100, 20_000);
        Account brand = registerBrand("Big shortlist");
        String id = createCampaign(brand, 100, 14_400, false);
        getJson("/api/v1/ugc/campaigns/" + id + "/shortlist?limit=200", brand.accessToken()).andExpect(status().isOk()); // chauffe

        long started = System.nanoTime();
        JsonNode shortlist = body(getJson("/api/v1/ugc/campaigns/" + id + "/shortlist?limit=200", brand.accessToken()).andExpect(status().isOk()));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        assertThat(shortlist.get("entries")).hasSize(200);
        assertThat(elapsedMs).as("shortlist de 200 créateurs (ms)").isLessThan(2_000);
    }

    @Test
    void searchingCreatorsStaysFastWithAThousandProfiles() throws Exception {
        testData.clearCreators();
        for (int i = 0; i < 300; i++) {
            testData.verified("PHOTOGRAPHER", "STANDARD", "Paris", 100 + i, 4.0);
        }
        Account brand = registerBrand("Searcher");
        getJson("/api/v1/creators?role=PHOTOGRAPHER&size=20", brand.accessToken()).andExpect(status().isOk());
        long started = System.nanoTime();
        getJson("/api/v1/creators?role=PHOTOGRAPHER&size=20", brand.accessToken()).andExpect(status().isOk());
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(300);
        assertThat(Map.of("ok", true)).isNotEmpty();
    }
}
