package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Audit des contrôles d'accès, sur TOUS les endpoints (spec section 11 : « contrôle d'accès à deux niveaux : rôle ET
 * propriétaire de la ressource »). Le test parcourt les routes réellement enregistrées :
 * <ul>
 *   <li>sans jeton : 401 partout, sauf la courte liste des routes publiques ;</li>
 *   <li>route réservée à un rôle ({@code @PreAuthorize} ou /admin) : 403 pour chacun des autres rôles, même avec un corps
 *       invalide (le rôle est contrôlé avant la validation) ;</li>
 *   <li>route ouverte à tout utilisateur connecté : elle doit figurer dans {@link #OWNER_CHECKED} avec la façon dont le
 *       propriétaire est contrôlé (les tests fonctionnels vérifient chaque refus). Une nouvelle route non classée
 *       fait échouer ce test : on ne peut pas oublier de la sécuriser.</li>
 * </ul>
 */
class AccessControlAuditIT extends AbstractApiTest {

    /** Routes publiques : authentification, sonde de santé, webhook Stripe (signature). */
    private static final List<String> PUBLIC_PREFIXES = List.of("/api/v1/auth/", "/api/v1/health", "/api/v1/webhooks/stripe", "/api/v1/content/");

    /**
     * Routes sans rôle imposé : tout utilisateur connecté peut les appeler, et le SERVICE contrôle que la ressource lui
     * appartient (404 sinon, pour ne pas révéler son existence) ou ne renvoie que ses propres données.
     */
    private static final Map<String, String> OWNER_CHECKED = Map.ofEntries(
            // propres données de l'utilisateur connecté
            Map.entry("GET /api/v1/me", "données du jeton"),
            Map.entry("PUT /api/v1/me", "données du jeton"),
            Map.entry("GET /api/v1/me/export", "données du jeton"),
            Map.entry("POST /api/v1/conversations/{id}/uploads/presign", "participant de la conversation (404 sinon)"),
            Map.entry("POST /api/v1/reports", "le signalant doit voir le contenu : participant du message ou portfolio public (404 sinon)"),
            Map.entry("GET /api/v1/reports/mine", "filtrés sur l'utilisateur"),
            Map.entry("GET /api/v1/support/tickets/{ticketId}", "ticket du demandeur ou équipe (404 sinon)"),
            Map.entry("POST /api/v1/support/tickets/{ticketId}/messages", "ticket du demandeur ou équipe (404 sinon)"),
            Map.entry("POST /api/v1/support/tickets/{ticketId}/close", "ticket du demandeur ou équipe (404 sinon)"),
            Map.entry("POST /api/v1/ugc/campaign-creators/{id}/disputes", "la marque de la campagne ou le créateur concerné (404 sinon)"),
            Map.entry("POST /api/v1/me/erasure", "données du jeton + mot de passe"),
            Map.entry("GET /api/v1/notifications", "filtrées sur l'utilisateur"),
            Map.entry("GET /api/v1/notifications/unread-count", "filtrées sur l'utilisateur"),
            Map.entry("POST /api/v1/notifications/{id}/read", "notification de l'utilisateur"),
            Map.entry("POST /api/v1/notifications/read-all", "filtrées sur l'utilisateur"),
            Map.entry("GET /api/v1/notifications/preferences", "filtrées sur l'utilisateur"),
            Map.entry("PUT /api/v1/notifications/preferences", "filtrées sur l'utilisateur"),
            Map.entry("POST /api/v1/devices", "appareil de l'utilisateur"),
            // catalogue public pour tout connecté
            Map.entry("GET /api/v1/production-types", "référentiel"),
            Map.entry("GET /api/v1/production-types/{id}", "référentiel"),
            Map.entry("GET /api/v1/campaign-sizes", "référentiel"),
            Map.entry("GET /api/v1/rate-ranges", "référentiel"),
            Map.entry("GET /api/v1/ugc/taxonomy", "référentiel"),
            Map.entry("GET /api/v1/creators", "recherche : créateurs vérifiés uniquement"),
            Map.entry("GET /api/v1/creators/{id}", "profil public (privé si non vérifié : propriétaire ou admin)"),
            // ressources dont le propriétaire est contrôlé par le service (marque, membre du booking, participant, admin)
            Map.entry("GET /api/v1/bookings", "liste filtrée sur le rôle et le propriétaire"),
            Map.entry("GET /api/v1/bookings/{id}", "BookingService.accessible"),
            Map.entry("GET /api/v1/bookings/{id}/history", "BookingService.accessible"),
            Map.entry("POST /api/v1/bookings", "marque propriétaire du brief"),
            Map.entry("POST /api/v1/bookings/{id}/members/{memberId}/accept", "membre invité"),
            Map.entry("POST /api/v1/bookings/{id}/members/{memberId}/decline", "membre invité"),
            Map.entry("POST /api/v1/bookings/{id}/cancel", "marque propriétaire ou admin"),
            Map.entry("GET /api/v1/bookings/{bookingId}/payment", "marque, membre (sa part) ou admin"),
            Map.entry("GET /api/v1/bookings/{bookingId}/deliveries", "BookingService.requireAccess"),
            Map.entry("POST /api/v1/bookings/{bookingId}/reviews", "participant d'un booking COMPLETED"),
            Map.entry("GET /api/v1/ugc/offers/{id}", "le créateur invité (404 sinon, ou si l'offre n'est pas envoyée)"),
            Map.entry("GET /api/v1/bookings/{bookingId}/reviews", "BookingService.requireAccess + avis écrits ou reçus par l'appelant"),
            Map.entry("GET /api/v1/bookings/{bookingId}/disputes", "BookingService.requireAccess + créateur de l'équipe"),
            Map.entry("GET /api/v1/ugc/campaign-creators/{id}/disputes", "la marque de la campagne, le créateur concerné ou l'admin (404 sinon)"),
            Map.entry("POST /api/v1/bookings/{bookingId}/disputes", "participant du booking"),
            Map.entry("GET /api/v1/conversations", "participant"),
            Map.entry("GET /api/v1/conversations/{id}/messages", "participant"),
            Map.entry("POST /api/v1/conversations/{id}/messages", "participant"),
            Map.entry("POST /api/v1/conversations/{id}/read", "participant"),
            Map.entry("GET /api/v1/briefs", "marque propriétaire ou admin"),
            Map.entry("GET /api/v1/briefs/{id}", "marque propriétaire ou admin"),
            Map.entry("GET /api/v1/ugc/campaigns", "marque propriétaire ou admin (créateur : 403 dans le service)"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}/history", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}/brief", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}/creators", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}/payment", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaigns/{id}/dashboard", "UgcCampaignService.brandCampaign"),
            Map.entry("GET /api/v1/ugc/campaign-creators/{id}/deliverables", "UgcCampaignService.participation"),
            Map.entry("GET /api/v1/ugc/campaign-creators/{id}/shipping", "UgcCampaignService.participation (adresse : créateur et marque)"),
            Map.entry("PUT /api/v1/ugc/campaign-creators/{id}/shipping", "UgcCampaignService.participation (admin refusé)"),
            Map.entry("POST /api/v1/ugc/campaign-creators/{id}/insights", "UgcCampaignService.participation (admin refusé)"),
            Map.entry("GET /api/v1/ugc/campaign-creators/{id}/insights", "UgcCampaignService.participation"),
            // place de marché : le service contrôle le propriétaire (404 sinon)
            Map.entry("GET /api/v1/jobs/{id}", "marque propriétaire, créateur (mission ouverte ou déjà candidat) ou admin (404 sinon)"),
            Map.entry("GET /api/v1/gigs", "services publiés de créateurs vérifiés"),
            Map.entry("GET /api/v1/gigs/{id}", "service publié, sinon son auteur ou l'admin (404 sinon)"),
            Map.entry("GET /api/v1/quotes", "devis de l'appelant (marque ou créateur ; admin : 403 dans le service)"),
            Map.entry("GET /api/v1/quotes/{id}", "la marque ou le créateur du devis (404 sinon)"),
            Map.entry("GET /api/v1/creators/{creatorId}/agency", "profil public d'une agence (sans pourcentages)"),
            Map.entry("POST /api/v1/quotes/{id}/decline", "la marque ou le créateur du devis (404 sinon ; admin : 403 dans le service)"));

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private record Endpoint(HttpMethod method, String pattern, HandlerMethod handler) {
        String key() {
            return method + " " + pattern;
        }
    }

    private List<Endpoint> endpoints() {
        List<Endpoint> out = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mappings.getHandlerMethods().entrySet()) {
            Set<String> patterns = e.getKey().getPathPatternsCondition() == null ? Set.of()
                    : new TreeSet<>(e.getKey().getPathPatternsCondition().getPatternValues());
            for (String pattern : patterns) {
                if (!pattern.startsWith("/api/")) {
                    continue; // erreurs, actuator, springdoc : gérés par la chaîne de sécurité
                }
                Set<org.springframework.web.bind.annotation.RequestMethod> methods = e.getKey().getMethodsCondition().getMethods();
                for (var m : methods) {
                    out.add(new Endpoint(HttpMethod.valueOf(m.name()), pattern, e.getValue()));
                }
            }
        }
        out.sort(java.util.Comparator.comparing(Endpoint::key));
        return out;
    }

    private static List<String> rolesOf(Endpoint endpoint) {
        if (endpoint.pattern().startsWith("/api/v1/admin/")) {
            return List.of("ADMIN");
        }
        PreAuthorize rule = AnnotatedElementUtils.findMergedAnnotation(endpoint.handler().getMethod(), PreAuthorize.class);
        if (rule == null) {
            rule = AnnotatedElementUtils.findMergedAnnotation(endpoint.handler().getBeanType(), PreAuthorize.class);
        }
        if (rule == null) {
            return List.of();
        }
        List<String> roles = new ArrayList<>();
        for (String role : List.of("BRAND", "CREATOR", "ADMIN")) {
            if (rule.value().contains("'" + role + "'")) {
                roles.add(role);
            }
        }
        assertThat(roles).as("expression @PreAuthorize non reconnue : " + rule.value()).isNotEmpty();
        return roles;
    }

    private static String concrete(String pattern) {
        return pattern.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
    }

    private int call(Endpoint endpoint, String token) throws Exception {
        var request = request(endpoint.method(), concrete(endpoint.pattern()));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (endpoint.method() != HttpMethod.GET && endpoint.method() != HttpMethod.DELETE) {
            request.contentType("application/json").content("{}");
        }
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        return response.getStatus();
    }

    // ------------------------------------------------------------------ audit

    @Test
    void everyEndpointRefusesAnonymousCallsExceptTheShortPublicList() throws Exception {
        List<String> exposed = new ArrayList<>();
        for (Endpoint e : endpoints()) {
            boolean isPublic = PUBLIC_PREFIXES.stream().anyMatch(p -> e.pattern().startsWith(p));
            int status = call(e, null);
            if (!isPublic && status != 401) {
                exposed.add(e.key() + " -> " + status);
            }
        }
        assertThat(exposed).as("endpoints accessibles sans authentification").isEmpty();
    }

    @Test
    void roleRestrictedEndpointsRefuseEveryOtherRoleBeforeValidatingTheBody() throws Exception {
        Map<String, String> tokens = new TreeMap<>();
        tokens.put("BRAND", registerBrand("Audit Brand").accessToken());
        tokens.put("CREATOR", registerCreator("Audit Creator", "UGC_CREATOR").accessToken());
        tokens.put("ADMIN", adminAccount().accessToken());

        List<String> leaks = new ArrayList<>();
        int checked = 0;
        for (Endpoint e : endpoints()) {
            List<String> allowed = rolesOf(e);
            if (allowed.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, String> role : tokens.entrySet()) {
                if (!allowed.contains(role.getKey())) {
                    checked++;
                    int status = call(e, role.getValue());
                    if (status != 403) {
                        leaks.add(role.getKey() + " on " + e.key() + " -> " + status);
                    }
                }
            }
        }
        assertThat(checked).as("nombre de contrôles de rôle effectués").isGreaterThan(80);
        assertThat(leaks).as("rôles non autorisés qui n'obtiennent pas 403").isEmpty();
    }

    @Test
    void everyOpenEndpointIsClassifiedAsOwnerCheckedByItsService() {
        List<String> unclassified = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        for (Endpoint e : endpoints()) {
            seen.add(e.key());
            boolean isPublic = PUBLIC_PREFIXES.stream().anyMatch(p -> e.pattern().startsWith(p));
            if (!isPublic && rolesOf(e).isEmpty() && !OWNER_CHECKED.containsKey(e.key())) {
                unclassified.add(e.key());
            }
        }
        assertThat(unclassified).as("endpoints sans rôle ni classement « propriétaire contrôlé par le service » (à sécuriser ou à classer)").isEmpty();
        // la liste ne ment pas : chaque entrée correspond à une route qui existe encore
        List<String> stale = OWNER_CHECKED.keySet().stream().filter(k -> !seen.contains(k)).sorted().toList();
        assertThat(stale).as("entrées de la liste qui ne correspondent à aucune route").isEmpty();
    }

    @Test
    void ownerCheckedEndpointsHideOtherUsersResourcesBehindA404() throws Exception {
        // échantillon : une ressource qui n'existe pas ou n'appartient pas à l'appelant ressemble à « introuvable », jamais à 200 ni 403 détaillé
        String brand = registerBrand("Hidden").accessToken();
        for (String path : List.of("/api/v1/bookings/" + UUID.randomUUID(), "/api/v1/briefs/" + UUID.randomUUID(),
                "/api/v1/ugc/campaigns/" + UUID.randomUUID(), "/api/v1/ugc/campaign-creators/" + UUID.randomUUID() + "/shipping",
                "/api/v1/conversations/" + UUID.randomUUID() + "/messages", "/api/v1/bookings/" + UUID.randomUUID() + "/payment")) {
            assertThat(mvc.perform(request(HttpMethod.GET, path).header("Authorization", "Bearer " + brand)).andReturn().getResponse().getStatus())
                    .as(path).isEqualTo(404);
        }
    }
}
