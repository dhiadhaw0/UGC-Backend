package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Service IA (FastAPI). L'adresse et le jeton viennent des variables d'environnement {@code AI_SERVICE_URL} et
 * {@code AI_SERVICE_TOKEN}. Le branchement lui-même est un paramètre métier ({@code platform_settings.ai_enabled}),
 * modifiable à chaud par l'admin ; sans adresse configurée, l'IA reste inactive quoi qu'il arrive.
 */
@ConfigurationProperties(prefix = "yougc.ai")
public record AiProperties(
        String baseUrl,
        String token,
        @DefaultValue("2000") int timeoutMs,
        @DefaultValue("20000") int briefTimeoutMs,
        @DefaultValue("2") int maxAttempts,
        @DefaultValue("200") long retryBackoffMs,
        @DefaultValue("200") int batchSize,
        @DefaultValue("PT1H") Duration cacheTtl,
        @DefaultValue("10") int circuitWindow,
        @DefaultValue("5") int circuitMinCalls,
        @DefaultValue("50") float circuitFailureRate,
        @DefaultValue("30") int circuitOpenSeconds) {

    public boolean configured() {
        return baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank();
    }
}
