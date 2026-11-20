package com.yougc.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.RateLimitProperties;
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
import java.time.Duration;

/**
 * Limitation de débit, placée après l'authentification JWT dans la chaîne de sécurité. Les routes d'authentification
 * ont chacune leur plafond (par IP : le client n'est pas encore connu) ; le reste de l'API est limité par utilisateur
 * connecté, à défaut par IP. Réponse 429 en RFC 7807 avec {@code Retry-After}.
 * Non déclarée comme bean : elle n'est montée que dans la chaîne de sécurité (sinon Spring Boot l'enregistrerait deux fois).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration TEN_MINUTES = Duration.ofMinutes(10);

    private final RateLimiter limiter;
    private final RateLimitProperties props;
    private final ObjectMapper mapper;

    public RateLimitFilter(RateLimiter limiter, RateLimitProperties props, ObjectMapper mapper) {
        this.limiter = limiter;
        this.props = props;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !props.enabled()
                || "OPTIONS".equals(request.getMethod())
                || path.startsWith("/api/v1/webhooks/") // appelé par Stripe : authentifié par signature
                || path.startsWith("/api/v1/health")
                || path.startsWith("/actuator/health")
                || path.startsWith("/ws");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String rule;
        int limit;
        Duration window;
        String subject;
        if (path.equals("/api/v1/auth/login")) {
            rule = "login"; limit = props.loginLimit(); window = MINUTE; subject = request.getRemoteAddr();
        } else if (path.equals("/api/v1/auth/register")) {
            rule = "register"; limit = props.registerLimit(); window = TEN_MINUTES; subject = request.getRemoteAddr();
        } else if (path.equals("/api/v1/auth/forgot-password") || path.equals("/api/v1/auth/reset-password")
                || path.equals("/api/v1/auth/resend-verification") || path.equals("/api/v1/auth/verify-email")) {
            rule = "recovery"; limit = props.recoveryLimit(); window = TEN_MINUTES; subject = request.getRemoteAddr();
        } else if (path.equals("/api/v1/auth/refresh")) {
            rule = "refresh"; limit = props.refreshLimit(); window = MINUTE; subject = request.getRemoteAddr();
        } else {
            rule = "api"; limit = props.apiLimit(); window = MINUTE; subject = subjectOf(request);
        }
        RateLimiter.Decision decision = limiter.check(rule, subject, limit, window);
        response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
        if (!decision.allowed()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSec()));
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getWriter(), ApiError.of(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests: retry in " + decision.retryAfterSec() + " seconds"));
            return;
        }
        chain.doFilter(request, response);
    }

    /** L'utilisateur connecté (identifiant du jeton), sinon l'adresse IP. */
    private static String subjectOf(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "u:" + auth.getName();
        }
        return "ip:" + request.getRemoteAddr();
    }
}
