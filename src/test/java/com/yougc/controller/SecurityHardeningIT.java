package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** En-têtes de sécurité, identifiant de corrélation, contrôle de rôle avant validation, métriques réservées aux admins. */
class SecurityHardeningIT extends AbstractApiTest {

    @Test
    void apiResponsesCarrySecurityHeaders() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/health")).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                .andExpect(header().string("Permissions-Policy", "geolocation=(), microphone=(), camera=(), payment=()"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void httpsResponsesAskBrowsersToStayOnHttps() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/health").secure(true)).andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", "max-age=31536000 ; includeSubDomains"));
        // en HTTP clair, l'en-tête serait ignoré par les navigateurs : il n'est pas envoyé
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/health")).andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void errorsAreAlsoProtected() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"));
    }

    @Test
    void swaggerUiKeepsItsOwnPolicySoItStillWorks() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Content-Security-Policy"));
    }

    // ------------------------------------------------------------------ identifiant de corrélation

    @Test
    void everyResponseCarriesACorrelationId() throws Exception {
        String id = mvc.perform(MockMvcRequestBuilders.get("/api/v1/health")).andExpect(header().exists("X-Request-Id"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(UUID.fromString(id)).isNotNull();
        String other = mvc.perform(MockMvcRequestBuilders.get("/api/v1/health")).andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(other).isNotEqualTo(id);
    }

    @Test
    void aSafeClientIdIsKeptAndAnUnsafeOneIsReplaced() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/health").header("X-Request-Id", "mobile-app-0123456789"))
                .andExpect(header().string("X-Request-Id", "mobile-app-0123456789"));
        for (String unsafe : new String[]{"short", "has spaces in it!!", "<script>alert(1)</script>", "x".repeat(200)}) {
            String used = mvc.perform(MockMvcRequestBuilders.get("/api/v1/health").header("X-Request-Id", unsafe))
                    .andReturn().getResponse().getHeader("X-Request-Id");
            assertThat(used).isNotEqualTo(unsafe);
            assertThat(UUID.fromString(used)).isNotNull();
        }
    }

    // ------------------------------------------------------------------ rôle avant validation

    @Test
    void aWrongRoleGetsA403BeforeAnyValidationDetail() throws Exception {
        Account brand = registerBrand("Guard");
        Account creator = registerCreator("Guard Creator", "UGC_CREATOR");
        Account admin = adminAccount();

        // corps invalide + mauvais rôle : 403, jamais un 400 qui détaille les champs attendus
        postJson("/api/v1/ugc/campaigns", creator.accessToken(), Map.of()).andExpect(status().isForbidden());
        postJson("/api/v1/ugc/campaigns", admin.accessToken(), Map.of()).andExpect(status().isForbidden());
        postJson("/api/v1/bookings/" + UUID.randomUUID() + "/uploads/presign", brand.accessToken(), Map.of()).andExpect(status().isForbidden());
        putJson("/api/v1/creators/me/ugc-profile", brand.accessToken(), Map.of()).andExpect(status().isForbidden());
        postJson("/api/v1/admin/disputes/" + UUID.randomUUID() + "/resolve", brand.accessToken(), Map.of()).andExpect(status().isForbidden());
        postJson("/api/v1/bookings/" + UUID.randomUUID() + "/refund", brand.accessToken(), Map.of("amount", "x")).andExpect(status().isForbidden());

        // le bon rôle, lui, voit bien ses erreurs de validation
        postJson("/api/v1/ugc/campaigns", brand.accessToken(), Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // et sans jeton : 401
        postJson("/api/v1/ugc/campaigns", null, Map.of()).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ métriques

    @Test
    void metricsAreReservedForAdmins() throws Exception {
        getJson("/actuator/prometheus", null).andExpect(status().isUnauthorized());
        getJson("/actuator/prometheus", registerBrand("Metrics").accessToken()).andExpect(status().isForbidden());
        var scrape = getJson("/actuator/prometheus", adminAccount().accessToken()).andReturn().getResponse();
        assertThat(scrape.getStatus()).as("prometheus scrape status").isEqualTo(200);
        assertThat(scrape.getContentAsString()).contains("jvm_memory_used_bytes");
        // la sonde de santé reste publique
        mvc.perform(MockMvcRequestBuilders.get("/actuator/health")).andExpect(status().isOk());
    }
}
