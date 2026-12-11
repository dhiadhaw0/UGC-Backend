package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contrats de cession des droits : modèles, brouillon, signature de la marque, signature ou refus du créateur. */
class ContractIT extends AbstractPaymentTest {

    private Scenario team() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        return s;
    }

    private String base(Scenario s) {
        return "/api/v1/bookings/" + s.bookingId + "/project/contracts";
    }

    private String frenchTemplate(Account who) throws Exception {
        for (JsonNode t : body(getJson("/api/v1/contract-templates", who.accessToken()).andExpect(status().isOk()))) {
            if (t.get("language").asText().equals("fr") && t.get("code").asText().equals("USAGE_RIGHTS")) {
                return t.get("id").asText();
            }
        }
        throw new IllegalStateException("no French template");
    }

    private Map<String, Object> terms() {
        return Map.of("usageScopes", List.of("SOCIAL", "WEBSITE"), "territoryCodes", List.of("TN", "FR"), "perpetual", false,
                "usageMonths", 12, "exclusivityMonths", 3, "exclusivityNote", "Mode et beauté uniquement.");
    }

    private JsonNode draft(Scenario s, UUID creatorId) throws Exception {
        return body(postJson(base(s), s.brand.accessToken(), Map.of("creatorId", creatorId.toString(),
                "templateId", frenchTemplate(s.brand), "terms", terms())).andExpect(status().isCreated()));
    }

    private Map<String, Object> sign(String name) {
        return Map.of("signedName", name, "accepted", true);
    }

    private long notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Long.class, userId, type);
    }

    // ------------------------------------------------------------------ modèles

    @Test
    void brandsReadActiveTemplatesAndOnlyAdminsManageThem() throws Exception {
        Scenario s = team();
        assertThat(body(getJson("/api/v1/contract-templates", s.brand.accessToken())).size()).isGreaterThanOrEqualTo(2);
        getJson("/api/v1/contract-templates", s.videographer.accessToken()).andExpect(status().isForbidden());

        String admin = adminAccount().accessToken();
        String code = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase().replaceAll("[0-9]", "X");
        Map<String, Object> request = Map.of("code", code, "language", "fr", "title", "Mon modèle",
                "body", "Entre {{BRAND_NAME}} et {{CREATOR_NAME}} : rémunération {{FEE}}.", "active", true);
        postJson("/api/v1/admin/contract-templates", s.brand.accessToken(), request).andExpect(status().isForbidden());
        String id = body(postJson("/api/v1/admin/contract-templates", admin, request).andExpect(status().isCreated())).get("id").asText();
        postJson("/api/v1/admin/contract-templates", admin, request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEMPLATE_ALREADY_EXISTS"));
        postJson("/api/v1/admin/contract-templates", admin, Map.of("code", code + "B", "language", "fr", "title", "x",
                "body", "Bonjour {{VARIABLE_INCONNUE}} et {{BRAND_NAME}}.", "active", true))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TEMPLATE_UNKNOWN_VARIABLE"));
        postJson("/api/v1/admin/contract-templates", admin, Map.of("code", "bad code", "language", "de", "title", "x",
                "body", "trop court", "active", true)).andExpect(status().isBadRequest());

        // désactivé : plus proposé aux marques
        putJson("/api/v1/admin/contract-templates/" + id, admin, Map.of("code", code, "language", "fr", "title", "Mon modèle",
                "body", "Entre {{BRAND_NAME}} et {{CREATOR_NAME}} : rémunération {{FEE}}.", "active", false)).andExpect(status().isOk());
        var codes = StreamSupport.stream(body(getJson("/api/v1/contract-templates", s.brand.accessToken())).spliterator(), false)
                .map(t -> t.get("code").asText()).toList();
        assertThat(codes).doesNotContain(code);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id = ?", Long.class, UUID.fromString(id))).isEqualTo(2);
        deleteJson("/api/v1/admin/contract-templates/" + id, admin).andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------ cycle complet

    @Test
    void theBrandDraftsAndSignsThenTheCreatorSignsAndTheContentIsFrozenWithItsFingerprint() throws Exception {
        Scenario s = team();
        JsonNode d = draft(s, s.videographerId);
        String id = d.get("id").asText();
        String url = base(s) + "/" + id;
        assertThat(d.get("status").asText()).isEqualTo("DRAFT");
        assertThat(d.get("version").asInt()).isEqualTo(1);
        assertThat(d.get("body").asText()).doesNotContain("{{").contains("réseaux sociaux, site web").contains("TN, FR").contains("12 mois")
                .contains("3 mois").contains("Mode et beauté uniquement.");
        assertThat(d.get("worldwide").asBoolean()).isFalse();
        assertThat(d.path("contentHash").isMissingNode() || d.get("contentHash").isNull()).isTrue();

        // la marque modifie son brouillon : le texte est rendu à nouveau
        putJson(url, s.brand.accessToken(), Map.of("usageScopes", List.of("PAID_ADS"), "perpetual", true, "exclusivityMonths", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.worldwide").value(true))
                .andExpect(jsonPath("$.body", org.hamcrest.Matchers.containsString("publicité payante en ligne")))
                .andExpect(jsonPath("$.body", org.hamcrest.Matchers.containsString("monde entier")));
        // le créateur ne voit pas encore le brouillon dans l'action de signature
        postJson(url + "/sign", s.videographer.accessToken(), sign("Lina")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CONTRACT_STATE"));

        postJson(url + "/propose", s.brand.accessToken(), Map.of("signedName", "Sami", "accepted", false))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ACCEPTANCE_REQUIRED"));
        JsonNode proposed = body(postJson(url + "/propose", s.brand.accessToken(), sign("Sami Ben Ali")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROPOSED")));
        String hash = proposed.get("contentHash").asText();
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(proposed.get("signatures")).hasSize(1);
        assertThat(proposed.get("signatures").get(0).get("role").asText()).isEqualTo("BRAND");
        assertThat(notifications(s.videographer.userId(), "CONTRACT_PROPOSED")).isEqualTo(1);

        // gelé : plus de modification, de suppression ni de seconde proposition
        putJson(url, s.brand.accessToken(), terms()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_CONTRACT_STATE"));
        deleteJson(url, s.brand.accessToken()).andExpect(status().isConflict());
        postJson(url + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isConflict());
        // un créateur ne signe ni pour la marque ni le contrat d'un autre
        postJson(url + "/propose", s.videographer.accessToken(), sign("Lina")).andExpect(status().isForbidden());
        postJson(url + "/sign", s.audio.accessToken(), sign("Autre")).andExpect(status().isNotFound());
        postJson(url + "/sign", s.brand.accessToken(), sign("Sami")).andExpect(status().isForbidden());

        postJson(url + "/sign", s.videographer.accessToken(), Map.of("signedName", "Lina", "accepted", false))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ACCEPTANCE_REQUIRED"));
        JsonNode signed = body(postJson(url + "/sign", s.videographer.accessToken(), sign("Lina Gharbi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SIGNED")));
        assertThat(signed.get("contentHash").asText()).isEqualTo(hash);
        assertThat(signed.get("signatures")).hasSize(2);
        assertThat(notifications(s.brand.userId(), "CONTRACT_SIGNED")).isEqualTo(1);
        postJson(url + "/sign", s.videographer.accessToken(), sign("Lina")).andExpect(status().isConflict());
        // les deux signatures portent l'empreinte du même contenu
        assertThat(jdbc.queryForList("SELECT DISTINCT content_hash FROM contract_signatures WHERE contract_id = ?", String.class,
                UUID.fromString(id))).containsExactly(hash);

        // plus de nouveau contrat pour ce créateur tant que celui-ci est signé
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(),
                "templateId", frenchTemplate(s.brand), "terms", terms())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_ALREADY_SIGNED"));
    }

    @Test
    void aTamperedContractCannotBeSigned() throws Exception {
        Scenario s = team();
        String id = draft(s, s.videographerId).get("id").asText();
        postJson(base(s) + "/" + id + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isOk());
        jdbc.update("UPDATE booking_contracts SET body = body || ' (modifié en base)' WHERE id = ?", UUID.fromString(id));

        postJson(base(s) + "/" + id + "/sign", s.videographer.accessToken(), sign("Lina")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_TAMPERED"));
        assertThat(jdbc.queryForObject("SELECT status FROM booking_contracts WHERE id = ?", String.class, UUID.fromString(id))).isEqualTo("PROPOSED");
    }

    @Test
    void aDeclinedOrWithdrawnContractLetsTheBrandStartANewVersion() throws Exception {
        Scenario s = team();
        String first = draft(s, s.videographerId).get("id").asText();
        postJson(base(s) + "/" + first + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isOk());
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(),
                "templateId", frenchTemplate(s.brand), "terms", terms())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_ALREADY_EXISTS"));

        postJson(base(s) + "/" + first + "/decline", s.videographer.accessToken(), Map.of("reason", " ")).andExpect(status().isBadRequest());
        postJson(base(s) + "/" + first + "/decline", s.brand.accessToken(), Map.of("reason", "x")).andExpect(status().isForbidden());
        postJson(base(s) + "/" + first + "/decline", s.videographer.accessToken(), Map.of("reason", "Durée trop longue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.declineReason").value("Durée trop longue"));
        assertThat(notifications(s.brand.userId(), "CONTRACT_DECLINED")).isEqualTo(1);

        JsonNode second = draft(s, s.videographerId);
        assertThat(second.get("version").asInt()).isEqualTo(2);
        String secondId = second.get("id").asText();
        postJson(base(s) + "/" + secondId + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isOk());
        postJson(base(s) + "/" + secondId + "/withdraw", s.videographer.accessToken(), null).andExpect(status().isForbidden());
        postJson(base(s) + "/" + secondId + "/withdraw", s.brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        assertThat(draft(s, s.videographerId).get("version").asInt()).isEqualTo(3);
        // retirée : le créateur ne peut plus la signer
        postJson(base(s) + "/" + secondId + "/sign", s.videographer.accessToken(), sign("Lina")).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ règles

    @Test
    void termsAndPartiesAreValidated() throws Exception {
        Scenario s = team();
        String template = frenchTemplate(s.brand);
        UUID outsider = creatorIdOf(registerCreator("Intruse", "PHOTOGRAPHER"));

        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", outsider.toString(), "templateId", template, "terms", terms()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREATOR_NOT_IN_TEAM"));
        postJson(base(s), s.videographer.accessToken(), Map.of("creatorId", s.videographerId.toString(), "templateId", template,
                "terms", terms())).andExpect(status().isForbidden());
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(), "templateId", UUID.randomUUID().toString(),
                "terms", terms())).andExpect(status().isNotFound());
        Map<String, Object> noScope = Map.of("usageScopes", List.of(), "perpetual", true, "exclusivityMonths", 0);
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(), "templateId", template, "terms", noScope))
                .andExpect(status().isBadRequest());
        Map<String, Object> noDuration = Map.of("usageScopes", List.of("WEBSITE"), "perpetual", false, "exclusivityMonths", 0);
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(), "templateId", template, "terms", noDuration))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("USAGE_DURATION_REQUIRED"));
        Map<String, Object> badCountry = Map.of("usageScopes", List.of("WEBSITE"), "territoryCodes", List.of("tn"), "perpetual", true, "exclusivityMonths", 0);
        postJson(base(s), s.brand.accessToken(), Map.of("creatorId", s.videographerId.toString(), "templateId", template, "terms", badCountry))
                .andExpect(status().isBadRequest());
    }

    @Test
    void creatorsOnlySeeTheirOwnContractsAndAdminsOnlyRead() throws Exception {
        Scenario s = team();
        String mine = draft(s, s.videographerId).get("id").asText();
        String theirs = draft(s, s.audioId).get("id").asText();
        postJson(base(s) + "/" + mine + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isOk());

        assertThat(body(getJson(base(s), s.brand.accessToken())).size()).isEqualTo(2);
        JsonNode list = body(getJson(base(s), s.videographer.accessToken()));
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("id").asText()).isEqualTo(mine);
        assertThat(list.get(0).get("signedByBrand").asBoolean()).isTrue();
        assertThat(list.get(0).get("signedByCreator").asBoolean()).isFalse();
        getJson(base(s) + "/" + theirs, s.videographer.accessToken()).andExpect(status().isNotFound());
        getJson(base(s) + "/" + theirs + "/pdf", s.videographer.accessToken()).andExpect(status().isNotFound());
        getJson(base(s), registerCreator("Intruse", "PHOTOGRAPHER").accessToken()).andExpect(status().isNotFound());

        String admin = adminAccount().accessToken();
        assertThat(body(getJson(base(s), admin)).size()).isEqualTo(2);
        postJson(base(s), admin, Map.of("creatorId", s.videographerId.toString(), "templateId", frenchTemplate(s.brand), "terms", terms()))
                .andExpect(status().isForbidden());
    }

    @Test
    void theContractCanBeDownloadedAsAPdfAndAClosedBookingFreezesEverything() throws Exception {
        Scenario s = team();
        String id = draft(s, s.videographerId).get("id").asText();
        postJson(base(s) + "/" + id + "/propose", s.brand.accessToken(), sign("Sami")).andExpect(status().isOk());

        byte[] pdf = getJson(base(s) + "/" + id + "/pdf", s.videographer.accessToken()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));
        postJson(base(s) + "/" + id + "/sign", s.videographer.accessToken(), sign("Lina")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        getJson(base(s) + "/" + id, s.brand.accessToken()).andExpect(status().isOk());
    }
}
