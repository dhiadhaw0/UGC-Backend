package com.yougc.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Contrôle de rôle avant la validation du corps de la requête. Sans lui, {@code @PreAuthorize} (appliqué à l'appel de la
 * méthode) passe après la validation Bean Validation : un utilisateur du mauvais rôle recevrait un 400 détaillé au lieu
 * d'un 403. Cet intercepteur lit les {@code @PreAuthorize("hasRole(...)")} / {@code hasAnyRole(...)} du contrôleur et
 * refuse tout de suite ; l'annotation reste en place derrière (défense en profondeur) et reste seule juge des
 * expressions plus complexes.
 */
public class RoleGuardInterceptor implements HandlerInterceptor {

    private static final Pattern HAS_ROLE = Pattern.compile("^\\s*hasRole\\('([A-Z_]+)'\\)\\s*$");
    private static final Pattern HAS_ANY_ROLE = Pattern.compile("^\\s*hasAnyRole\\(((?:\\s*'[A-Z_]+'\\s*,?)+)\\)\\s*$");
    private static final Pattern ROLE_NAME = Pattern.compile("'([A-Z_]+)'");

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        PreAuthorize rule = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), PreAuthorize.class);
        if (rule == null) {
            rule = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), PreAuthorize.class);
        }
        List<String> roles = rule == null ? List.of() : rolesOf(rule.value());
        if (roles.isEmpty()) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()) {
            return true; // l'authentification est exigée par la chaîne de sécurité (401)
        }
        boolean allowed = auth.getAuthorities().stream().anyMatch(a -> roles.contains(a.getAuthority().replaceFirst("^ROLE_", "")));
        if (!allowed) {
            throw new AccessDeniedException("Role not allowed");
        }
        return true;
    }

    /** Les rôles d'une expression simple ; liste vide pour toute autre expression (laissée à Spring Security). */
    static List<String> rolesOf(String expression) {
        Matcher single = HAS_ROLE.matcher(expression);
        if (single.matches()) {
            return List.of(single.group(1));
        }
        Matcher any = HAS_ANY_ROLE.matcher(expression);
        if (any.matches()) {
            List<String> roles = new ArrayList<>();
            Matcher name = ROLE_NAME.matcher(any.group(1));
            while (name.find()) {
                roles.add(name.group(1));
            }
            return roles;
        }
        return List.of();
    }
}
