package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Notifications push Firebase Cloud Messaging (API HTTP v1). Désactivé par défaut : les push sont alors seulement
 * journalisés. Le compte de service Firebase se fournit en Base64 du fichier JSON ({@code base64 -w0 service-account.json}).
 */
@ConfigurationProperties(prefix = "yougc.fcm")
public record FcmProperties(
        @DefaultValue("false") boolean enabled,
        String projectId,
        String serviceAccountBase64,
        @DefaultValue("https://fcm.googleapis.com") String apiBase,
        @DefaultValue("2000") int connectTimeoutMs,
        @DefaultValue("3000") int readTimeoutMs) {
}
