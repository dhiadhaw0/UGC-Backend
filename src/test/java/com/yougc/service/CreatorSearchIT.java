package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recherche de créateurs : chaque test isole ses données avec un marqueur unique dans le texte libre (q). */
class CreatorSearchIT extends AbstractApiTest {

    /** Crée, remplit et (optionnellement) valide un créateur. */
    private UUID creator(Account admin, String marker, String name, String role, String country, String tier,
                          int rateMin, int rateMax, boolean available, boolean verified, double... ignored) throws Exception {
        Account c = registerCreator(name + " " + marker, role);
        Map<String, Object> p = new HashMap<>();
        p.put("displayName", name + " " + marker);
        p.put("username", "u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        p.put("primaryRole", role);
        p.put("location", "City-" + marker);
        p.put("country", country);
        p.put("budgetTier", tier);
        p.put("rateMin", rateMin);
        p.put("rateMax", rateMax);
        p.put("available", available);
        putJson("/api/v1/creators/me", c.accessToken(), p).andExpect(status().isOk());
        UUID id = creatorIdOf(c);
        if (verified) {
            verifyCreator(admin, id);
        }
        return id;
    }

    private List<String> names(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("content").forEach(n -> out.add(n.get("displayName").asText()));
        return out;
    }

    private JsonNode search(Account who, String query) throws Exception {
        return body(getJson("/api/v1/creators?" + query, who.accessToken()).andExpect(status().isOk()));
    }

    @Test
    void searchOnlyReturnsVerifiedCreatorsAndFiltersByRoleCountryTierAndRate() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Acme");
        String m = "m" + UUID.randomUUID().toString().substring(0, 6);
        creator(admin, m, "Alice", "PHOTOGRAPHER", "FR", "STANDARD", 200, 400, true, true);
        creator(admin, m, "Bob", "VIDEOGRAPHER", "FR", "PREMIUM", 800, 1500, true, true);
        creator(admin, m, "Chloe", "PHOTOGRAPHER", "BE", "BUDGET_FRIENDLY", 50, 150, true, true);
        creator(admin, m, "Dan", "PHOTOGRAPHER", "FR", "STANDARD", 200, 400, true, false); // non validé

        assertThat(names(search(brand, "q=" + m))).containsExactlyInAnyOrder(
                "Alice " + m, "Bob " + m, "Chloe " + m);
        assertThat(names(search(brand, "q=" + m + "&role=PHOTOGRAPHER"))).containsExactlyInAnyOrder(
                "Alice " + m, "Chloe " + m);
        assertThat(names(search(brand, "q=" + m + "&country=fr"))).containsExactlyInAnyOrder(
                "Alice " + m, "Bob " + m);
        assertThat(names(search(brand, "q=" + m + "&budgetTier=PREMIUM"))).containsExactly("Bob " + m);
        // fourchette demandée [100, 300] : chevauche Alice [200,400] et Chloe [50,150], pas Bob [800,1500]
        assertThat(names(search(brand, "q=" + m + "&minRate=100&maxRate=300"))).containsExactlyInAnyOrder(
                "Alice " + m, "Chloe " + m);
        assertThat(names(search(brand, "q=" + m + "&minRate=1000"))).containsExactly("Bob " + m);
        assertThat(names(search(brand, "q=" + m + "&maxRate=40"))).isEmpty();
    }

    @Test
    void searchMatchesSecondaryRoles() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Acme");
        String m = "m" + UUID.randomUUID().toString().substring(0, 6);
        Account c = registerCreator("Multi " + m, "PHOTOGRAPHER");
        putJson("/api/v1/creators/me", c.accessToken(), Map.of("displayName", "Multi " + m,
                "username", "u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "primaryRole", "PHOTOGRAPHER",
                "secondaryRoles", List.of("EDITOR", "MUA"), "available", true)).andExpect(status().isOk());
        verifyCreator(admin, creatorIdOf(c));

        assertThat(names(search(brand, "q=" + m + "&role=MUA"))).containsExactly("Multi " + m);
        assertThat(names(search(brand, "q=" + m + "&role=EDITOR"))).containsExactly("Multi " + m);
        assertThat(names(search(brand, "q=" + m + "&role=PHOTOGRAPHER"))).containsExactly("Multi " + m);
        assertThat(names(search(brand, "q=" + m + "&role=STUDIO"))).isEmpty();
    }

    @Test
    void searchFiltersByAvailabilityFlagAndBlockedPeriods() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Acme");
        String m = "m" + UUID.randomUUID().toString().substring(0, 6);
        creator(admin, m, "Free", "MODEL", "FR", "STANDARD", 100, 200, true, true);
        creator(admin, m, "Off", "MODEL", "FR", "STANDARD", 100, 200, false, true);
        // « Busy » est disponible mais bloquée du 10 au 20 mars 2027
        Account busy = registerCreator("Busy " + m, "MODEL");
        putJson("/api/v1/creators/me", busy.accessToken(), Map.of("displayName", "Busy " + m,
                "username", "u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "primaryRole", "MODEL",
                "available", true)).andExpect(status().isOk());
        putJson("/api/v1/creators/me/availability", busy.accessToken(), Map.of("entries", List.of(
                Map.of("startDate", "2027-03-10", "endDate", "2027-03-20", "kind", "BLOCKED")))).andExpect(status().isOk());
        verifyCreator(admin, creatorIdOf(busy));

        assertThat(names(search(brand, "q=" + m + "&available=true"))).containsExactlyInAnyOrder(
                "Free " + m, "Busy " + m);
        // période qui chevauche le blocage
        assertThat(names(search(brand, "q=" + m + "&available=true&availableFrom=2027-03-15&availableTo=2027-03-25")))
                .containsExactly("Free " + m);
        // période libre pour tous
        assertThat(names(search(brand, "q=" + m + "&available=true&availableFrom=2027-04-01&availableTo=2027-04-05")))
                .containsExactlyInAnyOrder("Free " + m, "Busy " + m);
        // une seule date : le 20 mars est encore bloqué
        assertThat(names(search(brand, "q=" + m + "&available=true&availableFrom=2027-03-20")))
                .containsExactly("Free " + m);
    }

    @Test
    void searchIsPaginatedAndSortable() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Acme");
        String m = "m" + UUID.randomUUID().toString().substring(0, 6);
        creator(admin, m, "A", "MODEL", "FR", "STANDARD", 300, 400, true, true);
        creator(admin, m, "B", "MODEL", "FR", "STANDARD", 100, 400, true, true);
        creator(admin, m, "C", "MODEL", "FR", "STANDARD", 200, 400, true, true);

        JsonNode page0 = search(brand, "q=" + m + "&size=2&page=0&sort=rateMin,asc");
        assertThat(names(page0)).containsExactly("B " + m, "C " + m);
        assertThat(page0.get("totalElements").asInt()).isEqualTo(3);
        assertThat(page0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page0.get("page").asInt()).isZero();

        assertThat(names(search(brand, "q=" + m + "&size=2&page=1&sort=rateMin,asc"))).containsExactly("A " + m);
        assertThat(names(search(brand, "q=" + m + "&sort=rateMin,desc"))).containsExactly("A " + m, "C " + m, "B " + m);
    }

    @Test
    void sortingByAnUnknownFieldIsABadRequestNotAServerError() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/creators?sort=passwordHash,asc", brand.accessToken())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
        getJson("/api/v1/creators?sort=userId", brand.accessToken()).andExpect(status().isBadRequest());
    }

    @Test
    void searchTextIsEscapedSoWildcardsAreLiteral() throws Exception {
        Account brand = registerBrand("Acme");

        // « % » seul ne doit pas tout renvoyer
        JsonNode result = search(brand, "q=%25zzz%25nomatch");
        assertThat(result.get("content")).isEmpty();
    }

    @Test
    void searchIsReservedToBrandsAndAdmins() throws Exception {
        Account creator = registerCreator("Snooper", "MODEL");
        Account admin = adminAccount();

        getJson("/api/v1/creators", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/creators", admin.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/creators", null).andExpect(status().isUnauthorized());
    }

    @Test
    void searchResultsDoNotLeakPrivateFields() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Acme");
        String m = "m" + UUID.randomUUID().toString().substring(0, 6);
        creator(admin, m, "Leak", "MODEL", "FR", "STANDARD", 100, 200, true, true);

        getJson("/api/v1/creators?q=" + m, brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].userId").doesNotExist())
                .andExpect(jsonPath("$.content[0].email").doesNotExist())
                .andExpect(jsonPath("$.content[0].bio").doesNotExist());
    }
}
