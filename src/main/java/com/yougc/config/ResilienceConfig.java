package com.yougc.config;

import com.yougc.exception.AiUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Résilience des appels au service IA : nouvelles tentatives (2 essais) et circuit breaker. Seules les pannes
 * ({@link AiUnavailableException}) comptent : un refus 4xx n'ouvre jamais le circuit et n'est pas réessayé.
 */
@Configuration
public class ResilienceConfig {

    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry(AiProperties props) {
        return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(props.circuitWindow())
                .minimumNumberOfCalls(props.circuitMinCalls())
                .failureRateThreshold(props.circuitFailureRate())
                .waitDurationInOpenState(Duration.ofSeconds(props.circuitOpenSeconds()))
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordException(e -> e instanceof AiUnavailableException)
                .build());
    }

    @Bean
    public RetryRegistry retryRegistry(AiProperties props) {
        return RetryRegistry.of(RetryConfig.custom()
                .maxAttempts(props.maxAttempts())
                .waitDuration(Duration.ofMillis(props.retryBackoffMs()))
                .retryOnException(e -> e instanceof AiUnavailableException)
                .build());
    }
}
