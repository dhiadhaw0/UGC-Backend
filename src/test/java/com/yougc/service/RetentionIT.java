package com.yougc.service;

import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Durées de conservation : les données périmées sont purgées, les écritures comptables et l'audit jamais. */
class RetentionIT extends AbstractPaymentTest {

    @Autowired
    private RetentionService retention;

    private static Timestamp ago(int days) {
        return Timestamp.from(Instant.now().minus(Duration.ofDays(days)));
    }

    private int count(String table, String where, Object... args) {
        return jdbc().queryForObject("SELECT count(*) FROM " + table + " WHERE " + where, Integer.class, args);
    }

    private org.springframework.jdbc.core.JdbcTemplate jdbc() {
        return jdbc;
    }

    @Test
    void expiredAndOldRowsArePurgedWhileRecentOnesStay() throws Exception {
        Account brand = registerBrand("Retention");
        UUID user = brand.userId();
        String marker = "retention-" + UUID.randomUUID();

        jdbc().update("INSERT INTO login_events (user_id, email, success, created_at) VALUES (?, ?, TRUE, ?)", user, marker + "-old@x.io", ago(400));
        jdbc().update("INSERT INTO login_events (user_id, email, success, created_at) VALUES (?, ?, TRUE, ?)", user, marker + "-new@x.io", ago(10));
        jdbc().update("INSERT INTO notifications (user_id, type, title, body, created_at) VALUES (?, 'NEW_MESSAGE', ?, 'b', ?)", user, marker + "-old", ago(200));
        jdbc().update("INSERT INTO notifications (user_id, type, title, body, created_at) VALUES (?, 'NEW_MESSAGE', ?, 'b', ?)", user, marker + "-new", ago(5));
        jdbc().update("INSERT INTO idempotency_keys (user_id, scope, idem_key, request_hash, response_body, created_at) VALUES (?, 's', ?, 'h', '{}'::jsonb, ?)",
                user, marker + "-old", ago(40));
        jdbc().update("INSERT INTO idempotency_keys (user_id, scope, idem_key, request_hash, response_body, created_at) VALUES (?, 's', ?, 'h', '{}'::jsonb, ?)",
                user, marker + "-new", ago(1));
        jdbc().update("INSERT INTO refresh_tokens (user_id, token_hash, expires_at) VALUES (?, ?, ?)", user, marker + "-expired", ago(60));
        jdbc().update("INSERT INTO refresh_tokens (user_id, token_hash, expires_at) VALUES (?, ?, ?)", user, marker + "-valid", Timestamp.from(Instant.now().plus(Duration.ofDays(10))));
        jdbc().update("INSERT INTO refresh_tokens (user_id, token_hash, expires_at) VALUES (?, ?, ?)", user, marker + "-just-expired", ago(3)); // pas encore 30 jours
        jdbc().update("INSERT INTO auth_tokens (user_id, type, token_hash, expires_at) VALUES (?, 'EMAIL_VERIFY', ?, ?)", user, marker + "-auth", ago(60));
        jdbc().update("INSERT INTO device_tokens (user_id, token, platform, last_seen_at) VALUES (?, ?, 'ANDROID', ?)", user, marker + "-device-old", ago(300));
        jdbc().update("INSERT INTO device_tokens (user_id, token, platform, last_seen_at) VALUES (?, ?, 'ANDROID', ?)", user, marker + "-device-new", ago(2));
        jdbc().update("INSERT INTO stripe_events (stripe_event_id, type, payload, created_at) VALUES (?, 'x', '{}'::jsonb, ?)", marker + "-old", ago(120));
        jdbc().update("INSERT INTO stripe_events (stripe_event_id, type, payload, created_at) VALUES (?, 'x', '{}'::jsonb, ?)", marker + "-new", ago(2));
        jdbc().update("INSERT INTO ai_prediction_logs (kind, source, model_version, features, created_at) VALUES ('SCORE', 'AI', ?, '{}'::jsonb, ?)", marker + "-old", ago(800));
        jdbc().update("INSERT INTO ai_prediction_logs (kind, source, model_version, features, created_at) VALUES ('SCORE', 'AI', ?, '{}'::jsonb, ?)", marker + "-new", ago(30));
        // ce qui ne doit JAMAIS être purgé : écritures comptables et audit
        int ledger = jdbc().queryForObject("SELECT count(*) FROM ledger_entries", Integer.class);
        int audit = jdbc().queryForObject("SELECT count(*) FROM audit_logs", Integer.class);

        Map<String, Integer> deleted = retention.purge();

        assertThat(count("login_events", "email = ?", marker + "-old@x.io")).isZero();
        assertThat(count("login_events", "email = ?", marker + "-new@x.io")).isEqualTo(1);
        assertThat(count("notifications", "title = ?", marker + "-old")).isZero();
        assertThat(count("notifications", "title = ?", marker + "-new")).isEqualTo(1);
        assertThat(count("idempotency_keys", "idem_key = ?", marker + "-old")).isZero();
        assertThat(count("idempotency_keys", "idem_key = ?", marker + "-new")).isEqualTo(1);
        assertThat(count("refresh_tokens", "token_hash = ?", marker + "-expired")).isZero();
        assertThat(count("refresh_tokens", "token_hash = ?", marker + "-valid")).isEqualTo(1);
        assertThat(count("refresh_tokens", "token_hash = ?", marker + "-just-expired")).isEqualTo(1);
        assertThat(count("auth_tokens", "token_hash = ?", marker + "-auth")).isZero();
        assertThat(count("device_tokens", "token = ?", marker + "-device-old")).isZero();
        assertThat(count("device_tokens", "token = ?", marker + "-device-new")).isEqualTo(1);
        assertThat(count("stripe_events", "stripe_event_id = ?", marker + "-old")).isZero();
        assertThat(count("stripe_events", "stripe_event_id = ?", marker + "-new")).isEqualTo(1);
        assertThat(count("ai_prediction_logs", "model_version = ?", marker + "-old")).isZero();
        assertThat(count("ai_prediction_logs", "model_version = ?", marker + "-new")).isEqualTo(1);
        assertThat(jdbc().queryForObject("SELECT count(*) FROM ledger_entries", Integer.class)).isEqualTo(ledger);
        assertThat(jdbc().queryForObject("SELECT count(*) FROM audit_logs", Integer.class)).isEqualTo(audit);
        assertThat(deleted.keySet()).contains("login_events", "notifications", "refresh_tokens", "stripe_events", "ai_prediction_logs");
        assertThat(deleted.get("login_events")).isGreaterThanOrEqualTo(1);
    }

    @Test
    void theDurationsAreSettingsTheAdminCanChange() throws Exception {
        Account brand = registerBrand("Retention 2");
        String title = "retention-" + UUID.randomUUID();
        jdbc().update("INSERT INTO notifications (user_id, type, title, body, created_at) VALUES (?, 'NEW_MESSAGE', ?, 'b', ?)", brand.userId(), title, ago(20));
        retention.purge();
        assertThat(count("notifications", "title = ?", title)).isEqualTo(1); // 20 jours < 180 jours

        jdbc().update("UPDATE platform_settings SET value = '10' WHERE key = 'retention_notifications_days'");
        try {
            retention.purge();
            assertThat(count("notifications", "title = ?", title)).isZero(); // 20 jours > 10 jours
        } finally {
            jdbc().update("UPDATE platform_settings SET value = '180' WHERE key = 'retention_notifications_days'");
        }
    }

    @Test
    void purgingTwiceIsHarmless() {
        retention.purge();
        Map<String, Integer> second = retention.purge();
        assertThat(second.values()).allMatch(n -> n >= 0);
    }
}
