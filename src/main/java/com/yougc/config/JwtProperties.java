package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Paramètres JWT. {@code secret} = clé HMAC-SHA256 encodée en Base64 (32 octets minimum),
 * fournie par variable d'environnement {@code JWT_SECRET} — jamais dans le dépôt.
 */
@ConfigurationProperties(prefix = "yougc.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("yougc") String issuer,
        @DefaultValue("15") int accessTtlMinutes,
        @DefaultValue("30") int refreshTtlDays) {
}
