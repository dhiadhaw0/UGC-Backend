package com.yougc.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Compteur à fenêtre fixe dans Redis (un incrément atomique par requête). Redis indisponible : on laisse passer
 * (la disponibilité de l'API prime sur la limitation) et on le journalise.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    /** INCR, puis EXPIRE à la création de la clé : atomique, donc jamais de compteur sans expiration. */
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return n
            """, Long.class);

    /**
     * @param allowed       la requête passe
     * @param limit         plafond de la fenêtre
     * @param remaining     requêtes restantes dans la fenêtre
     * @param retryAfterSec secondes avant la prochaine fenêtre
     */
    public record Decision(boolean allowed, int limit, int remaining, long retryAfterSec) {
    }

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final MeterRegistry metrics;

    public RateLimiter(StringRedisTemplate redis, Clock clock, MeterRegistry metrics) {
        this.redis = redis;
        this.clock = clock;
        this.metrics = metrics;
    }

    public Decision check(String rule, String subject, int limit, Duration window) {
        long windowSeconds = window.toSeconds();
        long now = clock.instant().getEpochSecond();
        long index = now / windowSeconds;
        long retryAfter = (index + 1) * windowSeconds - now;
        try {
            Long count = redis.execute(INCREMENT, List.of("rl:" + rule + ":" + subject + ":" + index), String.valueOf(windowSeconds + 5));
            long used = count == null ? 1 : count;
            boolean allowed = used <= limit;
            if (!allowed) {
                metrics.counter("yougc.ratelimit.rejected", "rule", rule).increment();
            }
            return new Decision(allowed, limit, (int) Math.max(0, limit - used), retryAfter);
        } catch (RuntimeException e) {
            log.warn("Rate limiting skipped, Redis is unavailable: {}", e.getMessage());
            metrics.counter("yougc.ratelimit.unavailable").increment();
            return new Decision(true, limit, limit, 0);
        }
    }
}
