package com.yougc.security;

import com.yougc.enums.AdminRole;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** La matrice des droits des administrateurs : fonction pure, une rubrique oubliée est réservée à SUPER. */
class AdminScopesTest {

    private static final String BASE = "/api/v1/admin";

    private static boolean ok(AdminRole role, String method, String path) {
        return AdminScopes.allows(role, method, BASE + path);
    }

    @Test
    void superCanDoEverythingIncludingUnlistedPaths() {
        assertThat(ok(AdminRole.SUPER, "GET", "/payments")).isTrue();
        assertThat(ok(AdminRole.SUPER, "PUT", "/settings/platform_fee_percent")).isTrue();
        assertThat(ok(AdminRole.SUPER, "POST", "/une-rubrique-future/x")).isTrue();
    }

    @Test
    void anUnlistedPathIsRefusedToEveryoneButSuper() {
        for (AdminRole role : new AdminRole[]{AdminRole.SUPPORT, AdminRole.FINANCE, AdminRole.MODERATION}) {
            assertThat(ok(role, "GET", "/une-rubrique-future")).as(role.name()).isFalse();
            assertThat(ok(role, "POST", "/une-rubrique-future/x")).as(role.name()).isFalse();
        }
    }

    @Test
    void everyRoleSeesItsOwnProfileAndTheDashboard() {
        for (AdminRole role : AdminRole.values()) {
            assertThat(ok(role, "GET", "/me")).as(role.name()).isTrue();
            assertThat(ok(role, "GET", "/dashboard")).as(role.name()).isTrue();
            assertThat(ok(role, "GET", "/home")).as("home " + role.name()).isTrue();
        }
    }

    @Test
    void theCatalogIsReservedToSuper() {
        for (AdminRole role : new AdminRole[]{AdminRole.SUPPORT, AdminRole.FINANCE, AdminRole.MODERATION}) {
            assertThat(ok(role, "GET", "/production-types")).as(role.name()).isFalse();
            assertThat(ok(role, "POST", "/production-types")).as(role.name()).isFalse();
            assertThat(ok(role, "PUT", "/campaign-sizes/1")).as(role.name()).isFalse();
            assertThat(ok(role, "GET", "/settings")).as(role.name()).isFalse();
            assertThat(AdminScopes.sectionsFor(role)).as(role.name()).doesNotContain("catalog", "settings");
        }
        assertThat(ok(AdminRole.SUPER, "PUT", "/production-types/1")).isTrue();
        assertThat(AdminScopes.sectionsFor(AdminRole.SUPER)).contains("catalog", "settings");
    }

    @Test
    void financeHandlesMoneyButNotModeration() {
        assertThat(ok(AdminRole.FINANCE, "GET", "/payments")).isTrue();
        assertThat(ok(AdminRole.FINANCE, "POST", "/withdrawals/123/pay")).isTrue();
        assertThat(ok(AdminRole.FINANCE, "PUT", "/creators/123/withholding-exemption")).isTrue();
        assertThat(ok(AdminRole.FINANCE, "POST", "/creators/123/verify")).isFalse();
        assertThat(ok(AdminRole.FINANCE, "POST", "/users/123/suspend")).isFalse();
        assertThat(ok(AdminRole.FINANCE, "PUT", "/settings/x")).isFalse();
        assertThat(ok(AdminRole.FINANCE, "GET", "/audit-logs")).isFalse();
        assertThat(ok(AdminRole.FINANCE, "POST", "/content/testimonials")).isFalse();
    }

    @Test
    void moderationVerifiesAndSuspendsButNeverTouchesMoney() {
        assertThat(ok(AdminRole.MODERATION, "POST", "/creators/verify-batch")).isTrue();
        assertThat(ok(AdminRole.MODERATION, "POST", "/reports/1/resolve")).isTrue();
        assertThat(ok(AdminRole.MODERATION, "POST", "/content/testimonials")).isTrue();
        assertThat(ok(AdminRole.MODERATION, "POST", "/users/123/suspend")).isTrue();
        assertThat(ok(AdminRole.MODERATION, "GET", "/payments")).isFalse();
        assertThat(ok(AdminRole.MODERATION, "PUT", "/creators/123/withholding-exemption")).isFalse();
        assertThat(ok(AdminRole.MODERATION, "POST", "/ugc/campaign-creators/1/refund")).isFalse();
    }

    @Test
    void supportReadsAccountsAndAnswersTicketsOnly() {
        assertThat(ok(AdminRole.SUPPORT, "GET", "/users")).isTrue();
        assertThat(ok(AdminRole.SUPPORT, "GET", "/users/123")).isTrue();
        assertThat(ok(AdminRole.SUPPORT, "POST", "/users/123/suspend")).isFalse();
        assertThat(ok(AdminRole.SUPPORT, "POST", "/support/tickets/1/reply")).isTrue();
        assertThat(ok(AdminRole.SUPPORT, "GET", "/payments")).isFalse();
        assertThat(ok(AdminRole.SUPPORT, "POST", "/creators/verify-batch")).isFalse();
    }

    @Test
    void managingAdministratorsAndTheirRolesIsForSuperOnly() {
        for (AdminRole role : new AdminRole[]{AdminRole.SUPPORT, AdminRole.FINANCE, AdminRole.MODERATION}) {
            assertThat(ok(role, "POST", "/admins")).as(role.name()).isFalse();
            assertThat(ok(role, "PUT", "/users/123/admin-role")).as(role.name()).isFalse();
        }
        assertThat(ok(AdminRole.SUPER, "PUT", "/users/123/admin-role")).isTrue();
    }

    @Test
    void anUnknownRoleHasNoAccessAtAll() {
        assertThat(AdminScopes.allows(null, "GET", BASE + "/me")).isFalse();
        assertThat(AdminScopes.sectionsFor(null)).isEmpty();
    }

    @Test
    void sectionsFollowTheMatrix() {
        assertThat(AdminScopes.sectionsFor(AdminRole.SUPER)).contains("payments", "users", "settings", "admins", "audit");
        assertThat(AdminScopes.sectionsFor(AdminRole.FINANCE)).contains("payments", "withdrawals", "dashboard")
                .doesNotContain("creators", "settings", "admins");
        assertThat(AdminScopes.sectionsFor(AdminRole.SUPPORT)).contains("users", "support")
                .doesNotContain("payments", "creators");
    }
}
