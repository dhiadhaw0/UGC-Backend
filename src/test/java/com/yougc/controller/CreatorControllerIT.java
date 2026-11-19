package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CreatorControllerIT extends AbstractApiTest {

    static Map<String, Object> profile(String username) {
        Map<String, Object> m = new HashMap<>();
        m.put("displayName", "Studio Lumière");
        m.put("username", username);
        m.put("bio", "Photographe de mode");
        m.put("primaryRole", "PHOTOGRAPHER");
        m.put("secondaryRoles", List.of("EDITOR", "PHOTOGRAPHER"));
        m.put("location", "Lyon");
        m.put("country", "fr");
        m.put("budgetTier", "STANDARD");
        m.put("rateMin", 300);
        m.put("rateMax", 900.5);
        m.put("currency", "eur");
        m.put("available", true);
        m.put("portfolioUrl", "https://portfolio.example.com/lumiere");
        m.put("experienceYears", 7);
        return m;
    }

    private String uniqueUsername() {
        return "user_" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void creatorUpdatesItsProfile() throws Exception {
        Account creator = registerCreator("Studio Lumière", "PHOTOGRAPHER");
        String username = uniqueUsername();

        putJson("/api/v1/creators/me", creator.accessToken(), profile(username))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.country").value("FR"))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.rateMin").value(300.0))
                .andExpect(jsonPath("$.rateMax").value(900.5))
                .andExpect(jsonPath("$.budgetTier").value("STANDARD"))
                // le rôle principal est retiré des rôles secondaires
                .andExpect(jsonPath("$.secondaryRoles.length()").value(1))
                .andExpect(jsonPath("$.secondaryRoles[0]").value("EDITOR"))
                // champs gérés par la plateforme : inchangés
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$.ratingCount").value(0));

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(jsonPath("$.bio").value("Photographe de mode"))
                .andExpect(jsonPath("$.experienceYears").value(7));
    }

    @Test
    void rateRangeMustBeConsistent() throws Exception {
        Account creator = registerCreator("Rate Test", "VIDEOGRAPHER");
        Map<String, Object> p = profile(uniqueUsername());
        p.put("rateMin", 1000);
        p.put("rateMax", 500);

        putJson("/api/v1/creators/me", creator.accessToken(), p)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void usernameMustBeUniqueIgnoringCase() throws Exception {
        Account first = registerCreator("First Creator", "MODEL");
        Account second = registerCreator("Second Creator", "MODEL");
        String username = uniqueUsername();
        putJson("/api/v1/creators/me", first.accessToken(), profile(username)).andExpect(status().isOk());

        putJson("/api/v1/creators/me", second.accessToken(), profile(username.toUpperCase()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        // on peut conserver son propre nom d'utilisateur
        putJson("/api/v1/creators/me", first.accessToken(), profile(username)).andExpect(status().isOk());
    }

    @Test
    void profileInputsAreValidated() throws Exception {
        Account creator = registerCreator("Validation Test", "MUA");

        Map<String, Object> badUsername = profile("a!");
        putJson("/api/v1/creators/me", creator.accessToken(), badUsername).andExpect(status().isBadRequest());

        Map<String, Object> badCountry = profile(uniqueUsername());
        badCountry.put("country", "FRA");
        putJson("/api/v1/creators/me", creator.accessToken(), badCountry).andExpect(status().isBadRequest());

        Map<String, Object> negativeRate = profile(uniqueUsername());
        negativeRate.put("rateMin", -1);
        putJson("/api/v1/creators/me", creator.accessToken(), negativeRate).andExpect(status().isBadRequest());

        Map<String, Object> missingRole = profile(uniqueUsername());
        missingRole.remove("primaryRole");
        putJson("/api/v1/creators/me", creator.accessToken(), missingRole).andExpect(status().isBadRequest());

        Map<String, Object> badUrl = profile(uniqueUsername());
        badUrl.put("portfolioUrl", "ftp://nope");
        putJson("/api/v1/creators/me", creator.accessToken(), badUrl).andExpect(status().isBadRequest());
    }

    @Test
    void brandsCannotUseCreatorSelfServiceEndpoints() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/creators/me", brand.accessToken()).andExpect(status().isForbidden());
        putJson("/api/v1/creators/me", brand.accessToken(), profile(uniqueUsername())).andExpect(status().isForbidden());
        putJson("/api/v1/creators/me/availability", brand.accessToken(), Map.of("entries", List.of()))
                .andExpect(status().isForbidden());
    }

    @Test
    void unverifiedCreatorIsOnlyVisibleToItsOwnerAndAdmins() throws Exception {
        Account creator = registerCreator("Pending Person", "STYLIST");
        Account other = registerCreator("Other Person", "STYLIST");
        Account brand = registerBrand("Acme");
        Account admin = adminAccount();
        UUID creatorId = creatorIdOf(creator);

        getJson("/api/v1/creators/" + creatorId, creator.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/creators/" + creatorId, admin.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/creators/" + creatorId, brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/creators/" + creatorId, other.accessToken()).andExpect(status().isNotFound());

        verifyCreator(admin, creatorId);

        getJson("/api/v1/creators/" + creatorId, brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Pending Person"))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.userId").doesNotExist());
        getJson("/api/v1/creators/" + UUID.randomUUID(), brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/creators/" + creatorId, null).andExpect(status().isUnauthorized());
    }

    // ---- disponibilité ----

    @Test
    void creatorReplacesItsAvailabilityCalendar() throws Exception {
        Account creator = registerCreator("Calendar Test", "AUDIO");

        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of("entries", List.of(
                Map.of("startDate", "2027-03-10", "endDate", "2027-03-20", "kind", "BLOCKED"),
                Map.of("startDate", "2027-01-05", "endDate", "2027-01-31", "kind", "AVAILABLE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].startDate").value("2027-01-05")) // trié par date
                .andExpect(jsonPath("$[1].kind").value("BLOCKED"));

        // remplacement complet
        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of("entries", List.of(
                Map.of("startDate", "2027-06-01", "endDate", "2027-06-02", "kind", "BLOCKED"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(jsonPath("$.availability.length()").value(1))
                .andExpect(jsonPath("$.availability[0].startDate").value("2027-06-01"));

        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of("entries", List.of()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void availabilityEntriesAreValidated() throws Exception {
        Account creator = registerCreator("Calendar Validation", "AUDIO");

        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of("entries", List.of(
                Map.of("startDate", "2027-03-20", "endDate", "2027-03-10", "kind", "BLOCKED"))))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of("entries", List.of(
                Map.of("startDate", "2027-03-10", "endDate", "2027-03-20", "kind", "MAYBE"))))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/creators/me/availability", creator.accessToken(), Map.of())
                .andExpect(status().isBadRequest());
    }
}
