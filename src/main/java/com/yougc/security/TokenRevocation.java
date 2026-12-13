package com.yougc.security;

import com.yougc.config.JwtProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * Révocation immédiate des jetons d'accès d'un utilisateur (compte effacé) : un JWT est valable jusqu'à son expiration
 * (15 min) sans interroger la base ; cette liste Redis, qui vit aussi longtemps qu'un jeton, comble ce délai. Redis
 * indisponible : on laisse passer (le compte est de toute façon anonymisé en base, la fenêtre reste de 15 min au plus).
 */
@Component
public class TokenRevocation {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocation.class);
    private static final String PREFIX = "revoked:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public TokenRevocation(StringRedisTemplate redis, JwtProperties jwt) {
        this.redis = redis;
        this.ttl = Duration.ofMinutes(jwt.accessTtlMinutes() + 1L);
    }

    public void revoke(UUID userId) {
        try {
            redis.opsForValue().set(PREFIX + userId, "1", ttl);
        } catch (RuntimeException e) {
            log.warn("Could not record the revocation of user {}: {}", userId, e.getMessage());
        }
    }

    /** Lève la révocation (compte réactivé) : la personne peut se reconnecter sans attendre l'expiration de l'inscription. */
    public void clear(UUID userId) {
        try {
            redis.delete(PREFIX + userId);
        } catch (RuntimeException e) {
            log.warn("Could not clear the revocation of user {}: {}", userId, e.getMessage());
        }
    }

    public boolean isRevoked(String subject) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(PREFIX + subject));
        } catch (RuntimeException e) {
            return false;
        }
    }
}
