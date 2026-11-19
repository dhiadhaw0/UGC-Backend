package com.yougc.service;

import com.yougc.dto.ClientInfo;
import com.yougc.util.TokenHasher;

import com.yougc.entity.RefreshToken;
import com.yougc.repository.RefreshTokenRepository;
import com.yougc.exception.ApiException;
import com.yougc.config.JwtProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Refresh tokens opaques : stockés hachés, à usage unique (rotation à chaque refresh).
 * Réutilisation d'un jeton déjà révoqué => tous les jetons de l'utilisateur sont révoqués (vol présumé).
 */
@Service
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 48;

    private final RefreshTokenRepository tokens;
    private final JwtProperties properties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository tokens, JwtProperties properties, Clock clock) {
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public IssuedToken issue(UUID userId, ClientInfo client) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(Duration.ofDays(properties.refreshTtlDays()));
        String raw = TokenHasher.generate(TOKEN_BYTES);
        tokens.save(new RefreshToken(userId, TokenHasher.sha256Hex(raw), expiresAt, client.userAgent(), client.ip()));
        return new IssuedToken(raw, expiresAt);
    }

    /** Révoque le jeton présenté et en émet un nouveau. */
    @Transactional(noRollbackFor = ApiException.class)
    public Rotation rotate(String raw, ClientInfo client) {
        Instant now = clock.instant();
        RefreshToken current = tokens.findByTokenHash(TokenHasher.sha256Hex(raw))
                .orElseThrow(() -> unauthorized("INVALID_REFRESH_TOKEN", "The refresh token is invalid"));
        if (current.isExpired(now)) {
            throw unauthorized("INVALID_REFRESH_TOKEN", "The refresh token has expired");
        }
        if (tokens.revokeIfActive(current.getId(), now) == 0) {
            // Jeton déjà utilisé ou révoqué : possible vol, on coupe toutes les sessions de l'utilisateur.
            tokens.revokeAllActiveForUser(current.getUserId(), now);
            throw unauthorized("REFRESH_TOKEN_REUSED", "The refresh token was already used; please sign in again");
        }
        return new Rotation(current.getUserId(), issue(current.getUserId(), client));
    }

    /** Déconnexion : idempotente, ne révèle rien sur l'existence du jeton. */
    @Transactional
    public void revoke(String raw) {
        tokens.findByTokenHash(TokenHasher.sha256Hex(raw))
                .ifPresent(t -> tokens.revokeIfActive(t.getId(), clock.instant()));
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        tokens.revokeAllActiveForUser(userId, clock.instant());
    }

    private static ApiException unauthorized(String code, String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, code, message);
    }

    public record IssuedToken(String raw, Instant expiresAt) {
    }

    public record Rotation(UUID userId, IssuedToken token) {
    }
}
