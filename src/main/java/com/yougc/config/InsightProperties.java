package com.yougc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Collecte automatique des statistiques des publications par API des réseaux (TikTok, Instagram, YouTube). Désactivée par
 * défaut. YouTube lit des statistiques publiques avec une clé de plateforme ({@code youtubeDataKey}) ; TikTok et Instagram
 * utilisent le jeton que le créateur a autorisé (table {@code creator_social_connections}).
 */
@ConfigurationProperties(prefix = "yougc.insights")
public record InsightProperties(
        @DefaultValue("false") boolean enabled,
        String youtubeDataKey,
        @DefaultValue("https://www.googleapis.com") String youtubeApiBase,
        @DefaultValue("https://open.tiktokapis.com") String tiktokApiBase,
        @DefaultValue("https://graph.facebook.com/v21.0") String instagramApiBase,
        @DefaultValue("2000") int connectTimeoutMs,
        @DefaultValue("5000") int readTimeoutMs) {
}
