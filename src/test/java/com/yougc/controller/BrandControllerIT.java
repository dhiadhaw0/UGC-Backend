package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BrandControllerIT extends AbstractApiTest {

    private Map<String, Object> update(String company) {
        return Map.of(
                "companyName", company,
                "industry", "Cosmétique",
                "website", "https://acme.example.com",
                "description", "Marque de soins",
                "location", "Paris",
                "targetGeo", Map.of("FR", 60, "BE", 40),
                "targetAge", Map.of("18-24", 30, "25-34", 50, "35-44", 20),
                "targetGender", Map.of("F", 70, "M", 30),
                "defaultBudget", 5000,
                "currency", "eur");
    }

    @Test
    void brandReadsItsProfileCreatedAtRegistration() throws Exception {
        Account brand = registerBrand("Acme");

        getJson("/api/v1/brands/me", brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyName").value("Acme"))
                .andExpect(jsonPath("$.currency").value("EUR"));
    }

    @Test
    void brandUpdatesItsProfileIncludingJsonbAudienceTargets() throws Exception {
        Account brand = registerBrand("Acme");

        putJson("/api/v1/brands/me", brand.accessToken(), update("Acme Beauty"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyName").value("Acme Beauty"))
                .andExpect(jsonPath("$.currency").value("EUR"));

        getJson("/api/v1/brands/me", brand.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.industry").value("Cosmétique"))
                .andExpect(jsonPath("$.targetGeo.FR").value(60))
                .andExpect(jsonPath("$.targetAge['25-34']").value(50))
                .andExpect(jsonPath("$.targetGender.F").value(70))
                .andExpect(jsonPath("$.defaultBudget").value(5000.0));
    }

    @Test
    void aBrandCannotModifyAnotherBrandsProfile() throws Exception {
        Account brandA = registerBrand("Brand A");
        Account brandB = registerBrand("Brand B");

        // A met à jour « son » profil : seul le profil de A change
        putJson("/api/v1/brands/me", brandA.accessToken(), update("Brand A renamed")).andExpect(status().isOk());

        getJson("/api/v1/brands/me", brandB.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyName").value("Brand B"))
                .andExpect(jsonPath("$.industry").doesNotExist());
        getJson("/api/v1/brands/me", brandA.accessToken())
                .andExpect(jsonPath("$.companyName").value("Brand A renamed"));
    }

    @Test
    void thereIsNoWayToTargetAnotherBrandsProfileById() throws Exception {
        Account brandA = registerBrand("Brand A");
        Account brandB = registerBrand("Brand B");
        String brandBId = body(getJson("/api/v1/brands/me", brandB.accessToken())).get("id").asText();

        // aucune route /brands/{id} : l'identité vient uniquement du jeton
        putJson("/api/v1/brands/" + brandBId, brandA.accessToken(), update("Hacked")).andExpect(status().is4xxClientError());
        getJson("/api/v1/brands/" + brandBId, brandA.accessToken()).andExpect(status().is4xxClientError());

        getJson("/api/v1/brands/me", brandB.accessToken()).andExpect(jsonPath("$.companyName").value("Brand B"));
    }

    @Test
    void aCreatorCannotAccessBrandEndpoints() throws Exception {
        Account creator = registerCreator("Zoe Photo", "PHOTOGRAPHER");

        getJson("/api/v1/brands/me", creator.accessToken()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        putJson("/api/v1/brands/me", creator.accessToken(), update("Nope")).andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        getJson("/api/v1/brands/me", null).andExpect(status().isUnauthorized());
        putJson("/api/v1/brands/me", null, update("Nope")).andExpect(status().isUnauthorized());
    }

    @Test
    void brandProfileInputsAreValidated() throws Exception {
        Account brand = registerBrand("Acme");

        putJson("/api/v1/brands/me", brand.accessToken(), Map.of("companyName", " ")).andExpect(status().isBadRequest());
        putJson("/api/v1/brands/me", brand.accessToken(),
                Map.of("companyName", "Acme", "website", "javascript:alert(1)")).andExpect(status().isBadRequest());
        putJson("/api/v1/brands/me", brand.accessToken(),
                Map.of("companyName", "Acme", "defaultBudget", -5)).andExpect(status().isBadRequest());
        putJson("/api/v1/brands/me", brand.accessToken(),
                Map.of("companyName", "Acme", "currency", "EURO")).andExpect(status().isBadRequest());
    }
}
