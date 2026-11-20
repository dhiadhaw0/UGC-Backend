package com.yougc.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.exception.ApiError;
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

/** Refuse (401) un jeton encore valide mais dont l'utilisateur a été révoqué (compte effacé). Montée dans la chaîne de sécurité. */
public class RevokedSubjectFilter extends OncePerRequestFilter {

    private final TokenRevocation revocation;
    private final ObjectMapper mapper;

    public RevokedSubjectFilter(TokenRevocation revocation, ObjectMapper mapper) {
        this.revocation = revocation;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken) && revocation.isRevoked(auth.getName())) {
            SecurityContextHolder.clearContext();
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getWriter(), ApiError.of(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "This session is no longer valid"));
            return;
        }
        chain.doFilter(request, response);
    }
}
