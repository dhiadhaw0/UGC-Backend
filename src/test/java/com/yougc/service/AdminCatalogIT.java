package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Catalogue en écriture : types de production, tailles de campagne, lecture des paramètres. */
class AdminCatalogIT extends AbstractApiTest {

    @Autowired
    JdbcClient jdbc;

    private static Map<String, Object> typeBody(String name, String category, boolean active, List<String> modes,
                                                List<Map<String, Object>> roles) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("category", category);
        m.put("complexity", "STANDARD");
        m.put("description", "Décrit");
        m.put("active", active);
        m.put("bookingModes", modes);
        m.put("defaultRoles", roles);
        return m;
    }

    private static Map<String, Object> role(String role, boolean required, int quantity) {
        return Map.of("role", role, "required", required, "quantity", quantity);
    }

    private static String unique(String prefix) {
        return prefix + " " + UUID.randomUUID().toString().substring(0, 6);
    }

    private List<String> namesOf(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.get("name").asText()));
        return out;
    }

    @Test
    void settingsAreReadableByASuperAdministratorOnly() throws Exception {
        Account root = adminAccount();
        JsonNode list = body(getJson("/api/v1/admin/settings", root.accessToken()).andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode s : list) {
            if ("platform_fee_percent".equals(s.get("key").asText())) {
                found = true;
                assertThat(s.get("value").asText()).isNotBlank();
                assertThat(s.get("description").asText()).isNotBlank();
            }
        }
        assertThat(found).isTrue();

        String email = uniqueEmail("fin");
        postJson("/api/v1/admin/admins", root.accessToken(),
                Map.of("email", email, "password", PASSWORD, "role", "FINANCE")).andExpect(status().isCreated());
        getJson("/api/v1/admin/settings", login(email, PASSWORD).accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/settings", registerBrand("X").accessToken()).andExpect(status().isForbidden());
    }

    @Test
    void aProductionTypeIsCreatedEditedDeactivatedAndAudited() throws Exception {
        Account root = adminAccount();
        Account brand = registerBrand("Catalogue SARL");
        String name = unique("Atelier");

        JsonNode created = body(postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(name, "PHOTO_PRODUCTION", true, List.of("BUILD", "SUGGEST"),
                        List.of(role("PHOTOGRAPHER", true, 1), role("MUA", false, 2))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.campaign").value(false)));
        String id = created.get("id").asText();
        assertThat(created.get("bookingModes")).hasSize(2);
        assertThat(created.get("defaultRoles")).hasSize(2);

        // visible dans le catalogue des utilisateurs tant qu'il est actif
        assertThat(namesOf(body(getJson("/api/v1/production-types", brand.accessToken()).andExpect(status().isOk()))))
                .contains(name);

        // nom déjà pris (casse ignorée)
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(name.toUpperCase(), "PHOTO_PRODUCTION", true, List.of("BUILD"), List.of(role("PHOTOGRAPHER", true, 1))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRODUCTION_TYPE_NAME_TAKEN"));

        // modification : nouveaux rôles et modes
        JsonNode updated = body(putJson("/api/v1/admin/production-types/" + id, root.accessToken(),
                typeBody(name, "PHOTO_PRODUCTION", true, List.of("CURATED"),
                        List.of(role("PHOTOGRAPHER", true, 3), role("STYLIST", true, 1), role("MODEL", false, 2))))
                .andExpect(status().isOk()));
        assertThat(updated.get("bookingModes")).hasSize(1);
        assertThat(updated.get("defaultRoles")).hasSize(3);

        // désactivation : retiré du catalogue public, toujours listé pour l'administration
        putJson("/api/v1/admin/production-types/" + id, root.accessToken(),
                typeBody(name, "PHOTO_PRODUCTION", false, List.of("CURATED"), List.of(role("PHOTOGRAPHER", true, 3))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        assertThat(namesOf(body(getJson("/api/v1/production-types", brand.accessToken())))).doesNotContain(name);
        assertThat(namesOf(body(getJson("/api/v1/admin/production-types", root.accessToken()).andExpect(status().isOk()))))
                .contains(name);

        assertThat(jdbc.sql("SELECT count(*) FROM audit_logs WHERE entity_id = :id AND action IN "
                + "('PRODUCTION_TYPE_CREATED','PRODUCTION_TYPE_UPDATED')").param("id", UUID.fromString(id))
                .query(Long.class).single()).isEqualTo(3L);
    }

    @Test
    void productionTypeRulesAreEnforced() throws Exception {
        Account root = adminAccount();
        // aucun rôle obligatoire
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("A"), "PHOTO_PRODUCTION", true, List.of("BUILD"), List.of(role("MUA", false, 1))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRODUCTION_TYPE_NEEDS_REQUIRED_ROLE"));
        // un rôle deux fois
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("B"), "PHOTO_PRODUCTION", true, List.of("BUILD"),
                        List.of(role("MUA", true, 1), role("MUA", true, 2))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DUPLICATE_ROLE"));
        // une campagne ne se réserve jamais en BUILD
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("C"), "CAMPAIGN_PRODUCTION", true, List.of("BUILD", "SUGGEST"), List.of(role("PHOTOGRAPHER", true, 1))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PRODUCTION_TYPE_CAMPAIGN_MODE"));
        // listes vides, quantité hors limites : validation du contrat
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("D"), "PHOTO_PRODUCTION", true, List.of(), List.of(role("MUA", true, 1))))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("E"), "PHOTO_PRODUCTION", true, List.of("BUILD"), List.of(role("MUA", true, 0))))
                .andExpect(status().isBadRequest());
        // un type ordinaire ne devient pas une campagne
        JsonNode created = body(postJson("/api/v1/admin/production-types", root.accessToken(),
                typeBody(unique("F"), "PHOTO_PRODUCTION", false, List.of("BUILD"), List.of(role("PHOTOGRAPHER", true, 1))))
                .andExpect(status().isCreated()));
        putJson("/api/v1/admin/production-types/" + created.get("id").asText(), root.accessToken(),
                typeBody(created.get("name").asText(), "CAMPAIGN_PRODUCTION", false, List.of("SUGGEST"), List.of(role("PHOTOGRAPHER", true, 1))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PRODUCTION_TYPE_CAMPAIGN_FIXED"));
        putJson("/api/v1/admin/production-types/" + UUID.randomUUID(), root.accessToken(),
                typeBody(unique("G"), "PHOTO_PRODUCTION", false, List.of("BUILD"), List.of(role("PHOTOGRAPHER", true, 1))))
                .andExpect(status().isNotFound());
    }

    @Test
    void aCampaignSizeIsEditedWithItsRangesAndRolesThenRestored() throws Exception {
        Account root = adminAccount();
        JsonNode sizes = body(getJson("/api/v1/admin/campaign-sizes", root.accessToken()).andExpect(status().isOk()));
        JsonNode small = null;
        JsonNode large = null;
        for (JsonNode s : sizes) {
            if ("S".equals(s.get("size").asText())) {
                small = s;
            }
            if ("L".equals(s.get("size").asText())) {
                large = s;
            }
        }
        assertThat(small).isNotNull();
        assertThat(large).isNotNull();
        String smallId = small.get("id").asText();
        Map<String, Object> original = sizeBody(small);
        try {
            // petit budget plus large, un rôle de plus
            Map<String, Object> edited = new HashMap<>(original);
            edited.put("maxBudget", 3000);
            edited.put("description", "Petite campagne revue");
            edited.put("roles", List.of(Map.of("role", "PHOTOGRAPHER", "quantity", 2), Map.of("role", "MODEL", "quantity", 1)));
            JsonNode after = body(putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), edited)
                    .andExpect(status().isOk()));
            assertThat(after.get("maxBudget").decimalValue().intValue()).isEqualTo(3000);
            assertThat(after.get("roles")).hasSize(2);

            // chevauchement avec la taille M
            Map<String, Object> overlap = new HashMap<>(original);
            overlap.put("maxBudget", 5000);
            putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), overlap)
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CAMPAIGN_SIZE_OVERLAP"));
            // minimum > maximum
            Map<String, Object> inverted = new HashMap<>(original);
            inverted.put("minPhotos", 50);
            putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), inverted)
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CAMPAIGN_SIZE_RANGE_INVALID"));
            // trop de décimales pour l'euro
            Map<String, Object> precise = new HashMap<>(original);
            precise.put("maxBudget", 2500.005);
            putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), precise)
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_PRECISION_INVALID"));
            // devise inconnue
            Map<String, Object> badCurrency = new HashMap<>(original);
            badCurrency.put("currency", "XXX");
            putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), badCurrency)
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CURRENCY_NOT_SUPPORTED"));
            assertThat(jdbc.sql("SELECT count(*) FROM audit_logs WHERE entity_id = :id AND action = 'CAMPAIGN_SIZE_UPDATED'")
                    .param("id", UUID.fromString(smallId)).query(Long.class).single()).isEqualTo(1L);
        } finally {
            // la taille S est partagée avec les autres tests : on la remet comme on l'a trouvée
            putJson("/api/v1/admin/campaign-sizes/" + smallId, root.accessToken(), original).andExpect(status().isOk());
        }
    }

    private static Map<String, Object> sizeBody(JsonNode s) {
        Map<String, Object> m = new HashMap<>();
        m.put("minBudget", s.get("minBudget").decimalValue());
        m.put("maxBudget", s.get("maxBudget").decimalValue());
        m.put("minPhotos", s.get("minPhotos").asInt());
        m.put("maxPhotos", s.get("maxPhotos").asInt());
        m.put("minVideos", s.get("minVideos").asInt());
        m.put("maxVideos", s.get("maxVideos").asInt());
        m.put("description", s.get("description").asText());
        m.put("currency", s.get("currency").asText());
        List<Map<String, Object>> roles = new ArrayList<>();
        s.get("roles").forEach(r -> roles.add(Map.of("role", r.get("role").asText(), "quantity", r.get("quantity").asInt())));
        m.put("roles", roles);
        return m;
    }
}
