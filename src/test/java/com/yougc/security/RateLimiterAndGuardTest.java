package com.yougc.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;

class RateLimiterAndGuardTest {

    @SuppressWarnings("unchecked")
    @Test
    void whenRedisIsDownRequestsAreAllowedAndTheOutageIsCounted() {
        StringRedisTemplate redis = Mockito.mock(StringRedisTemplate.class);
        Mockito.when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenThrow(new IllegalStateException("down"));
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        RateLimiter limiter = new RateLimiter(redis, Clock.fixed(Instant.parse("2026-11-19T10:00:30Z"), ZoneOffset.UTC), metrics);

        RateLimiter.Decision decision = limiter.check("login", "1.2.3.4", 3, Duration.ofMinutes(1));
        assertThat(decision.allowed()).isTrue();
        assertThat(decision.remaining()).isEqualTo(3);
        assertThat(metrics.counter("yougc.ratelimit.unavailable").count()).isEqualTo(1.0);
    }

    @SuppressWarnings("unchecked")
    @Test
    void theCounterBeyondTheLimitIsRejectedWithTheTimeLeftInTheWindow() {
        StringRedisTemplate redis = Mockito.mock(StringRedisTemplate.class);
        Mockito.when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(4L);
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        RateLimiter limiter = new RateLimiter(redis, Clock.fixed(Instant.parse("2026-11-19T10:00:45Z"), ZoneOffset.UTC), metrics);

        RateLimiter.Decision decision = limiter.check("login", "1.2.3.4", 3, Duration.ofMinutes(1));
        assertThat(decision.allowed()).isFalse();
        assertThat(decision.remaining()).isZero();
        assertThat(decision.retryAfterSec()).isEqualTo(15);
        assertThat(metrics.counter("yougc.ratelimit.rejected", "rule", "login").count()).isEqualTo(1.0);
    }

    @Test
    void onlySimpleRoleExpressionsAreInterpretedByTheGuard() {
        assertThat(RoleGuardInterceptor.rolesOf("hasRole('ADMIN')")).containsExactly("ADMIN");
        assertThat(RoleGuardInterceptor.rolesOf(" hasRole('BRAND') ")).containsExactly("BRAND");
        assertThat(RoleGuardInterceptor.rolesOf("hasAnyRole('BRAND', 'ADMIN')")).containsExactly("BRAND", "ADMIN");
        assertThat(RoleGuardInterceptor.rolesOf("hasAnyRole('CREATOR','BRAND','ADMIN')")).containsExactly("CREATOR", "BRAND", "ADMIN");
        // une expression composée est laissée à Spring Security : jamais interprétée à moitié
        assertThat(RoleGuardInterceptor.rolesOf("hasRole('ADMIN') or #id == principal")).isEmpty();
        assertThat(RoleGuardInterceptor.rolesOf("isAuthenticated()")).isEmpty();
        assertThat(RoleGuardInterceptor.rolesOf("hasRole('admin')")).isEmpty();
        assertThat(RoleGuardInterceptor.rolesOf("")).isEqualTo(List.of());
    }
}
