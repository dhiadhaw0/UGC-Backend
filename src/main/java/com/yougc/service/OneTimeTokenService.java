package com.yougc.service;

import com.yougc.util.TokenHasher;

import com.yougc.entity.AuthToken;
import com.yougc.enums.AuthTokenType;
import com.yougc.repository.AuthTokenRepository;
import com.yougc.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Jetons à usage unique (vérification d'e-mail, mot de passe oublié) : hash en base, consommation atomique. */
@Service
public class OneTimeTokenService {

    private static final int TOKEN_BYTES = 32;

    private final AuthTokenRepository tokens;
    private final Clock clock;

    public OneTimeTokenService(AuthTokenRepository tokens, Clock clock) {
        this.tokens = tokens;
        this.clock = clock;
    }

    /** Émet un jeton (en clair) et invalide les précédents du même type pour cet utilisateur. */
    @Transactional
    public String issue(UUID userId, AuthTokenType type, Duration ttl) {
        Instant now = clock.instant();
        tokens.invalidateActive(userId, type, now);
        String raw = TokenHasher.generate(TOKEN_BYTES);
        tokens.save(new AuthToken(userId, type, TokenHasher.sha256Hex(raw), now.plus(ttl)));
        return raw;
    }

    /**
     * Consomme le jeton : inconnu, expiré ou déjà utilisé => 400 INVALID_TOKEN (même message dans tous les cas).
     * @return l'identifiant de l'utilisateur propriétaire du jeton
     */
    @Transactional(noRollbackFor = ApiException.class)
    public UUID consume(String raw, AuthTokenType type) {
        Instant now = clock.instant();
        AuthToken token = tokens.findByTokenHashAndType(TokenHasher.sha256Hex(raw), type)
                .orElseThrow(OneTimeTokenService::invalid);
        if (!token.getExpiresAt().isAfter(now) || tokens.markUsedIfUnused(token.getId(), now) == 0) {
            throw invalid();
        }
        return token.getUserId();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN", "The token is invalid or has expired");
    }
}
