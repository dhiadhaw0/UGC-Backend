package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Modération des comptes (suspension, historique, recherche), rôles d'administration et vérification par lot. */
class UserModerationIT extends AbstractApiTest {

    @Autowired
    JdbcClient jdbc;

    private Account adminWithRole(Account superAdmin, String role) throws Exception {
        String email = uniqueEmail("staff");
        postJson("/api/v1/admin/admins", superAdmin.accessToken(),
                Map.of("email", email, "password", PASSWORD, "firstName", "Staff", "role", role))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.adminRole").value(role));
        return login(email, PASSWORD);
    }

    @Test
    void eachAdministratorRoleOnlyOpensItsOwnSections() throws Exception {
        Account root = adminAccount();
        Account finance = adminWithRole(root, "FINANCE");
        Account moderation = adminWithRole(root, "MODERATION");
        Account support = adminWithRole(root, "SUPPORT");

        getJson("/api/v1/admin/payments", finance.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/admin/creators", finance.accessToken()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SCOPE_FORBIDDEN"));
        getJson("/api/v1/admin/creators", moderation.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/admin/payments", moderation.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/users", support.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/admin/audit-logs", support.accessToken()).andExpect(status().isForbidden());
        // les paramètres se lisent depuis l'item 26 (GET /admin/settings) : rubrique réservée au SUPER
        getJson("/api/v1/admin/settings", root.accessToken()).andExpect(status().isOk());
        getJson("/api/v1/admin/settings", finance.accessToken()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SCOPE_FORBIDDEN"));

        JsonNode me = body(getJson("/api/v1/admin/me", finance.accessToken()).andExpect(status().isOk()));
        assertThat(me.get("role").asText()).isEqualTo("FINANCE");
        List<String> sections = new ArrayList<>();
        me.get("sections").forEach(n -> sections.add(n.asText()));
        assertThat(sections).contains("payments", "withdrawals").doesNotContain("creators", "settings", "admins");

        // un administrateur sans rôle enregistré (compte historique) reste SUPER
        assertThat(body(getJson("/api/v1/admin/me", root.accessToken()).andExpect(status().isOk())).get("role").asText())
                .isEqualTo("SUPER");
        // et seul un SUPER gère les administrateurs
        postJson("/api/v1/admin/admins", finance.accessToken(),
                Map.of("email", uniqueEmail("x"), "password", PASSWORD, "role", "SUPER")).andExpect(status().isForbidden());
        // une marque n'ouvre rien du back-office
        getJson("/api/v1/admin/me", registerBrand("Acme").accessToken()).andExpect(status().isForbidden());
    }

    @Test
    void aRoleChangeAppliesImmediatelyAndNobodyEditsTheirOwnRole() throws Exception {
        Account root = adminAccount();
        Account staff = adminWithRole(root, "SUPPORT");
        getJson("/api/v1/admin/payments", staff.accessToken()).andExpect(status().isForbidden());

        putJson("/api/v1/admin/users/" + staff.userId() + "/admin-role", root.accessToken(), Map.of("role", "FINANCE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.adminRole").value("FINANCE"));
        // même jeton : le rôle est relu à chaque requête
        getJson("/api/v1/admin/payments", staff.accessToken()).andExpect(status().isOk());

        putJson("/api/v1/admin/users/" + root.userId() + "/admin-role", root.accessToken(), Map.of("role", "SUPPORT"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CANNOT_CHANGE_OWN_ROLE"));
        putJson("/api/v1/admin/users/" + registerBrand("B").userId() + "/admin-role", root.accessToken(), Map.of("role", "SUPPORT"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_AN_ADMINISTRATOR"));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_logs WHERE action = 'ADMIN_ROLE_CHANGED' AND entity_id = :id")
                .param("id", staff.userId()).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void suspendingCutsAccessAtOnceAndReactivatingRestoresIt() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Suspendue SARL");
        getJson("/api/v1/brands/me", brand.accessToken()).andExpect(status().isOk());

        postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", admin.accessToken(), Map.of("reason", " "))
                .andExpect(status().isBadRequest());
        JsonNode suspended = body(postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", admin.accessToken(),
                Map.of("reason", "Fraude suspectée")).andExpect(status().isOk()));
        assertThat(suspended.get("status").asText()).isEqualTo("SUSPENDED");
        assertThat(suspended.get("history")).hasSize(1);
        assertThat(suspended.get("history").get(0).get("reason").asText()).isEqualTo("Fraude suspectée");
        assertThat(suspended.get("history").get(0).get("actorEmail").asText()).isEqualTo(admin.email());

        // le jeton d'accès déjà émis ne marche plus, ni la connexion, ni le rafraîchissement
        getJson("/api/v1/brands/me", brand.accessToken()).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", null, Map.of("email", brand.email(), "password", PASSWORD))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_INACTIVE"));
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", brand.refreshToken()))
                .andExpect(status().is4xxClientError());

        postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", admin.accessToken(), Map.of("reason", "encore"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USER_ALREADY_SUSPENDED"));

        JsonNode back = body(postJson("/api/v1/admin/users/" + brand.userId() + "/reactivate", admin.accessToken(),
                Map.of("reason", "Vérifié")).andExpect(status().isOk()));
        assertThat(back.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(back.get("history")).hasSize(2);
        Account again = login(brand.email(), PASSWORD);
        getJson("/api/v1/brands/me", again.accessToken()).andExpect(status().isOk());

        postJson("/api/v1/admin/users/" + brand.userId() + "/reactivate", admin.accessToken(), Map.of())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USER_NOT_SUSPENDED"));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_logs WHERE entity_id = :id AND action IN ('USER_SUSPENDED','USER_REACTIVATED')")
                .param("id", brand.userId()).query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    void theHistoryIsAppendOnly() throws Exception {
        Account admin = adminAccount();
        Account brand = registerBrand("Historique SA");
        postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", admin.accessToken(), Map.of("reason", "test"))
                .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () ->
                jdbc.sql("UPDATE user_status_history SET reason = 'x' WHERE user_id = :id").param("id", brand.userId()).update());
    }

    @Test
    void anAdministratorCannotSuspendThemselvesAndOnlyASuperManagesAdministrators() throws Exception {
        Account root = adminAccount();
        Account moderator = adminWithRole(root, "MODERATION");
        postJson("/api/v1/admin/users/" + root.userId() + "/suspend", root.accessToken(), Map.of("reason", "oups"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CANNOT_SUSPEND_SELF"));
        // la modération peut suspendre une marque mais pas un autre administrateur
        postJson("/api/v1/admin/users/" + root.userId() + "/suspend", moderator.accessToken(), Map.of("reason", "x"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_TARGET_FORBIDDEN"));
        Account brand = registerBrand("Cible SARL");
        postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", moderator.accessToken(), Map.of("reason", "x"))
                .andExpect(status().isOk());
        // le SUPER suspend un autre administrateur : son jeton ne marche plus
        postJson("/api/v1/admin/users/" + moderator.userId() + "/suspend", root.accessToken(), Map.of("reason", "départ"))
                .andExpect(status().isOk());
        getJson("/api/v1/admin/me", moderator.accessToken()).andExpect(status().isUnauthorized());
        postJson("/api/v1/admin/users/" + UUID.randomUUID() + "/suspend", root.accessToken(), Map.of("reason", "x"))
                .andExpect(status().isNotFound());
    }

    @Test
    void searchFindsAccountsByTextTypeAndStatus() throws Exception {
        Account admin = adminAccount();
        String tag = "Zeta" + UUID.randomUUID().toString().substring(0, 6);
        Account brand = registerBrand(tag + " Studio");
        Account creator = registerCreator(tag + " Photo", "PHOTOGRAPHER");

        JsonNode byText = body(getJson("/api/v1/admin/users?q=" + tag.toLowerCase(), admin.accessToken()).andExpect(status().isOk()));
        assertThat(byText.get("totalElements").asLong()).isEqualTo(2L);
        JsonNode byEmail = body(getJson("/api/v1/admin/users?q=" + brand.email().substring(0, 14), admin.accessToken()).andExpect(status().isOk()));
        assertThat(byEmail.get("content").toString()).contains(brand.userId().toString());
        JsonNode onlyBrands = body(getJson("/api/v1/admin/users?q=" + tag + "&type=BRAND", admin.accessToken()));
        assertThat(onlyBrands.get("totalElements").asLong()).isEqualTo(1L);
        assertThat(onlyBrands.get("content").get(0).get("displayName").asText()).isEqualTo(tag + " Studio");
        // les jokers de LIKE sont des caractères ordinaires
        assertThat(body(getJson("/api/v1/admin/users?q=%25&type=BRAND", admin.accessToken())).get("totalElements").asLong()).isZero();

        postJson("/api/v1/admin/users/" + creator.userId() + "/suspend", admin.accessToken(), Map.of("reason", "x")).andExpect(status().isOk());
        JsonNode suspended = body(getJson("/api/v1/admin/users?q=" + tag + "&status=SUSPENDED", admin.accessToken()));
        assertThat(suspended.get("totalElements").asLong()).isEqualTo(1L);
        assertThat(suspended.get("content").get(0).get("id").asText()).isEqualTo(creator.userId().toString());

        JsonNode detail = body(getJson("/api/v1/admin/users/" + creator.userId(), admin.accessToken()).andExpect(status().isOk()));
        assertThat(detail.get("creatorId").isNull()).isFalse();
        assertThat(detail.get("verificationStatus").asText()).isEqualTo("PENDING");
    }

    @Test
    void verifyingCreatorsInBatchReportsEachOneAndAcceptsPartialSuccess() throws Exception {
        Account admin = adminAccount();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(creatorIdOf(registerCreator("Lot " + i, "PHOTOGRAPHER")).toString());
        }
        String ghost = UUID.randomUUID().toString();
        List<String> all = new ArrayList<>(ids);
        all.add(ghost);
        JsonNode result = body(postJson("/api/v1/admin/creators/verify-batch", admin.accessToken(),
                Map.of("creatorIds", all, "decision", "VERIFIED")).andExpect(status().isOk()));
        assertThat(result.get("succeeded").asInt()).isEqualTo(3);
        assertThat(result.get("failed").asInt()).isEqualTo(1);
        JsonNode last = result.get("results").get(3);
        assertThat(last.get("ok").asBoolean()).isFalse();
        assertThat(last.get("code").asText()).isEqualTo("NOT_FOUND");
        for (String id : ids) {
            assertThat(jdbc.sql("SELECT verification_status FROM creators WHERE id = :id").param("id", UUID.fromString(id))
                    .query(String.class).single()).isEqualTo("VERIFIED");
        }
        // plus de 50 identifiants, ou aucun : refusé en bloc
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            tooMany.add(UUID.randomUUID().toString());
        }
        postJson("/api/v1/admin/creators/verify-batch", admin.accessToken(), Map.of("creatorIds", tooMany, "decision", "VERIFIED"))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/creators/verify-batch", admin.accessToken(), Map.of("creatorIds", List.of(), "decision", "VERIFIED"))
                .andExpect(status().isBadRequest());
    }
}
