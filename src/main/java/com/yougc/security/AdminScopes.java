package com.yougc.security;

import com.yougc.enums.AdminRole;
import org.springframework.util.AntPathMatcher;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Matrice des droits des administrateurs : quel rôle peut appeler quel chemin de {@code /api/v1/admin/**}.
 * Fonction pure, testée : la première règle qui correspond l'emporte, et un chemin <b>absent</b> de la liste est réservé
 * à {@link AdminRole#SUPER} (on refuse par défaut : un nouvel écran d'administration n'est jamais ouvert par oubli).
 */
public final class AdminScopes {

    private static final String BASE = "/api/v1/admin";
    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    private static final Set<AdminRole> SUPER_ONLY = EnumSet.of(AdminRole.SUPER);
    private static final Set<AdminRole> EVERY_ROLE = EnumSet.allOf(AdminRole.class);

    private record Rule(String method, String pattern, Set<AdminRole> roles) {
        boolean matches(String requestMethod, String path) {
            return (method == null || method.equalsIgnoreCase(requestMethod)) && MATCHER.match(BASE + pattern, path);
        }
    }

    private static final List<Rule> RULES = new ArrayList<>();
    /** Rubrique de l'interface → chemin lu pour savoir si le rôle y a accès (même matrice : jamais deux listes à tenir). */
    private static final Map<String, String> SECTIONS = new LinkedHashMap<>();

    private static void rule(String method, String pattern, AdminRole... roles) {
        RULES.add(new Rule(method, pattern, EnumSet.copyOf(List.of(roles))));
    }

    private static void section(String key, String probePath) {
        SECTIONS.put(key, BASE + probePath);
    }

    static {
        rule(null, "/me", AdminRole.values());
        rule(null, "/dashboard", AdminRole.values());
        rule(null, "/home", AdminRole.values());

        rule(null, "/admins/**", AdminRole.SUPER);
        rule("GET", "/users", AdminRole.SUPER, AdminRole.SUPPORT, AdminRole.MODERATION);
        rule("GET", "/users/**", AdminRole.SUPER, AdminRole.SUPPORT, AdminRole.MODERATION);
        rule(null, "/users/*/admin-role", AdminRole.SUPER);
        rule(null, "/users/**", AdminRole.SUPER, AdminRole.MODERATION);

        rule(null, "/creators/*/withholding-exemption", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/creators/**", AdminRole.SUPER, AdminRole.MODERATION);
        rule(null, "/reports/**", AdminRole.SUPER, AdminRole.MODERATION);
        rule(null, "/files/**", AdminRole.SUPER, AdminRole.MODERATION);
        rule(null, "/briefs/**", AdminRole.SUPER, AdminRole.MODERATION);
        rule(null, "/content/**", AdminRole.SUPER, AdminRole.MODERATION, AdminRole.SUPPORT);
        rule(null, "/support/**", AdminRole.SUPER, AdminRole.SUPPORT);
        rule(null, "/disputes/**", AdminRole.SUPER, AdminRole.FINANCE, AdminRole.MODERATION);

        rule(null, "/payments/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/withdrawals/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/invoices/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/ugc/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/promo-codes/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/referrals/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/subscription-plans/**", AdminRole.SUPER, AdminRole.FINANCE);
        rule(null, "/brand-subscriptions/**", AdminRole.SUPER, AdminRole.FINANCE);

        // réglages, catalogue, modèles de contrat et journal d'audit : SUPER seul (règle par défaut, listée pour être lisible)
        rule(null, "/settings/**", AdminRole.SUPER);
        rule(null, "/rate-ranges/**", AdminRole.SUPER);
        rule(null, "/production-types/**", AdminRole.SUPER);
        rule(null, "/campaign-sizes/**", AdminRole.SUPER);
        rule(null, "/audit-logs/**", AdminRole.SUPER);
        rule(null, "/contract-templates/**", AdminRole.SUPER);

        section("dashboard", "/dashboard");
        section("users", "/users");
        section("creators", "/creators");
        section("payments", "/payments");
        section("disputes", "/disputes");
        section("withdrawals", "/withdrawals");
        section("invoices", "/invoices");
        section("promos", "/promo-codes");
        section("referrals", "/referrals");
        section("subscriptions", "/subscription-plans");
        section("support", "/support/tickets");
        section("reports", "/reports");
        section("files", "/files");
        section("briefs", "/briefs");
        section("content", "/content/pages");
        section("catalog", "/rate-ranges");
        section("settings", "/settings");
        section("audit", "/audit-logs");
        section("contractTemplates", "/contract-templates");
        section("admins", "/admins");
    }

    private AdminScopes() {
    }

    /** Rôles autorisés à appeler {@code method path} (toujours SUPER au minimum). */
    public static Set<AdminRole> rolesFor(String method, String path) {
        for (Rule rule : RULES) {
            if (rule.matches(method, path)) {
                return rule.roles();
            }
        }
        return SUPER_ONLY;
    }

    public static boolean allows(AdminRole role, String method, String path) {
        return role != null && rolesFor(method, path).contains(role);
    }

    /** Rubriques du back-office ouvertes à ce rôle (clés stables lues par l'application). */
    public static List<String> sectionsFor(AdminRole role) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, String> s : SECTIONS.entrySet()) {
            if (allows(role, "GET", s.getValue())) {
                keys.add(s.getKey());
            }
        }
        return keys;
    }

    static Set<AdminRole> everyRole() {
        return EVERY_ROLE;
    }
}
