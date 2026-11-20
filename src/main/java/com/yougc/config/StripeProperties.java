package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Stripe Connect (mode test en local et en staging). Les clés viennent des variables d'environnement
 * {@code STRIPE_SECRET_KEY} et {@code STRIPE_WEBHOOK_SECRET} ; sans clé, les paiements répondent 503.
 */
@ConfigurationProperties(prefix = "yougc.stripe")
public record StripeProperties(
        String secretKey,
        String webhookSecret,
        @DefaultValue("https://api.stripe.com") String apiBase,
        @DefaultValue("2024-06-20") String apiVersion,
        @DefaultValue("3000") int connectTimeoutMs,
        @DefaultValue("10000") int readTimeoutMs,
        @DefaultValue("2") int maxRetries,
        @DefaultValue("200") long retryBackoffMs,
        @DefaultValue("300") long webhookToleranceSeconds,
        @DefaultValue("20") int circuitWindow,
        @DefaultValue("10") int circuitMinCalls,
        @DefaultValue("30") int circuitOpenSeconds) {

    public boolean configured() {
        return secretKey != null && !secretKey.isBlank();
    }
}
