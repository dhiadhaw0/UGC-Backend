package com.yougc.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.enums.AdminRole;
import com.yougc.exception.ApiError;
import com.yougc.service.AdminRoles;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Refuse (403 {@code ADMIN_SCOPE_FORBIDDEN}) un administrateur qui appelle une rubrique que son rôle ne couvre pas.
 * Le rôle est relu en base à chaque requête : retirer un rôle prend effet immédiatement, sans attendre l'expiration du jeton.
 * Les non-administrateurs ne sont pas traités ici (la règle {@code hasRole('ADMIN')} de la chaîne les refuse).
 */
public class AdminScopeFilter extends OncePerRequestFilter {

    private static final String PREFIX = "/api/v1/admin/";

    private final AdminRoles roles;
    private final ObjectMapper mapper;

    public AdminScopeFilter(AdminRoles roles, ObjectMapper mapper) {
        this.roles = roles;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)
                && auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (admin) {
            AdminRole role = roles.roleOf(parse(auth.getName()));
            if (!AdminScopes.allows(role, request.getMethod(), request.getRequestURI())) {
                response.setStatus(HttpStatus.FORBIDDEN.value());
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                mapper.writeValue(response.getWriter(), ApiError.of(HttpStatus.FORBIDDEN, "ADMIN_SCOPE_FORBIDDEN",
                        "Your administrator role does not cover this section"));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static UUID parse(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
