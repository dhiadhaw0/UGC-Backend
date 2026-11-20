package com.yougc.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Durées de conservation (RGPD : ne garder une donnée que le temps nécessaire). Chaque durée est un paramètre de
 * {@code platform_settings} ({@code retention_*}). Ne sont JAMAIS purgés : le grand livre, les paiements, les
 * bookings, les livraisons et le journal d'audit (obligations comptables et preuve des décisions de l'administration).
 * Les données personnelles d'un compte supprimé sont traitées à part par {@link AccountErasureService}.
 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);

    private final JdbcClient jdbc;
    private final PlatformSettingsService settings;
    private final Clock clock;

    public RetentionService(JdbcClient jdbc, PlatformSettingsService settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    /** @return le nombre de lignes supprimées par table */
    @Transactional
    public Map<String, Integer> purge() {
        Instant now = clock.instant();
        Map<String, Integer> deleted = new LinkedHashMap<>();
        Timestamp tokens = cutoff(now, "retention_tokens_days");
        deleted.put("refresh_tokens", delete("DELETE FROM refresh_tokens WHERE expires_at < :cutoff", tokens));
        deleted.put("auth_tokens", delete("DELETE FROM auth_tokens WHERE expires_at < :cutoff", tokens));
        deleted.put("login_events", delete("DELETE FROM login_events WHERE created_at < :cutoff", cutoff(now, "retention_login_events_days")));
        deleted.put("notifications", delete("DELETE FROM notifications WHERE created_at < :cutoff", cutoff(now, "retention_notifications_days")));
        deleted.put("device_tokens", delete("DELETE FROM device_tokens WHERE coalesce(last_seen_at, created_at) < :cutoff", cutoff(now, "retention_device_days")));
        deleted.put("idempotency_keys", delete("DELETE FROM idempotency_keys WHERE created_at < :cutoff", cutoff(now, "retention_idempotency_days")));
        deleted.put("ai_prediction_logs", delete("DELETE FROM ai_prediction_logs WHERE created_at < :cutoff", cutoff(now, "retention_ai_logs_days")));
        deleted.put("stripe_events", delete("DELETE FROM stripe_events WHERE created_at < :cutoff", cutoff(now, "retention_stripe_events_days")));
        int total = deleted.values().stream().mapToInt(Integer::intValue).sum();
        if (total > 0) {
            log.info("Retention purge removed {} row(s): {}", total, deleted);
        }
        return deleted;
    }

    private Timestamp cutoff(Instant now, String settingKey) {
        return Timestamp.from(now.minus(Duration.ofDays(settings.getInt(settingKey))));
    }

    private int delete(String sql, Timestamp cutoff) {
        return jdbc.sql(sql).param("cutoff", cutoff).update();
    }
}
