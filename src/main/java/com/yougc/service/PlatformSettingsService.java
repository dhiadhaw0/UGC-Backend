package com.yougc.service;

import com.yougc.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * Accès aux paramètres métier de la table {@code platform_settings}
 * (délais, commission, plafond de révisions...). Jamais de valeur en dur dans le code (règle 8).
 */
@Service
public class PlatformSettingsService {

    private final JdbcClient jdbc;
    private final Clock clock;

    public PlatformSettingsService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<String> find(String key) {
        return jdbc.sql("SELECT value FROM platform_settings WHERE key = :key")
                .param("key", key)
                .query(String.class)
                .optional();
    }

    public String getString(String key) {
        return find(key).orElseThrow(() -> new ResourceNotFoundException("platform setting", key));
    }

    public int getInt(String key) {
        return Integer.parseInt(getString(key).trim());
    }

    public BigDecimal getDecimal(String key) {
        return new BigDecimal(getString(key).trim());
    }

    /** « true » (sans tenir compte de la casse) ; toute autre valeur vaut faux. */
    public boolean getBoolean(String key) {
        return "true".equalsIgnoreCase(getString(key).trim());
    }

    public Duration getHours(String key) {
        return Duration.ofHours(getInt(key));
    }

    public Duration getDays(String key) {
        return Duration.ofDays(getInt(key));
    }

    /** Mise à jour par l'admin (la traçabilité est assurée par {@code audit_logs} côté module admin). */
    public void update(String key, String value, java.util.UUID updatedBy) {
        int rows = jdbc.sql("""
                        UPDATE platform_settings
                           SET value = :value, updated_by = :updatedBy, updated_at = :now
                         WHERE key = :key
                        """)
                .param("value", value)
                .param("updatedBy", updatedBy)
                .param("now", java.sql.Timestamp.from(clock.instant()))
                .param("key", key)
                .update();
        if (rows == 0) {
            throw new ResourceNotFoundException("platform setting", key);
        }
    }

    /** Clés connues (section 10 de la spec). */
    public static final class Keys {
        public static final String INVITE_EXPIRY_HOURS = "invite_expiry_hours";
        public static final String MAX_REVISIONS = "max_revisions_per_deliverable";
        public static final String AUTO_APPROVE_DAYS = "auto_approve_days";
        public static final String PLATFORM_FEE_PERCENT = "platform_fee_percent";
        public static final String CANCELLATION_FEE_PERCENT = "cancellation_processing_fee_percent";
        public static final String DEADLINE_REMINDER_HOURS = "deadline_reminder_hours";
        public static final String LOGIN_MAX_FAILED_ATTEMPTS = "login_max_failed_attempts";
        public static final String LOGIN_LOCK_MINUTES = "login_lock_minutes";
        public static final String BULK_OFFERS_PER_MINUTE = "bulk_offers_per_minute";
        public static final String PORTFOLIO_MAX_ITEMS = "portfolio_max_items";
        public static final String UGC_MIN_CREATORS = "ugc_min_creators";
        public static final String UGC_MAX_CREATORS = "ugc_max_creators";
        public static final String UGC_DELIVERY_DAYS = "ugc_delivery_days";
        public static final String UGC_DEFAULT_PRICE = "ugc_default_price_per_video";
        public static final String UGC_DEFAULT_VIEWS = "ugc_default_avg_views";
        public static final String UGC_SHORTLIST_BUFFER_PERCENT = "ugc_shortlist_buffer_percent";
        public static final String AI_ENABLED = "ai_enabled";
        public static final String UGC_BENCHMARK_CPM = "ugc_benchmark_cpm";
        public static final String INVOICING_ENABLED = "invoicing_enabled";
        public static final String INVOICE_VAT_PERCENT = "invoice_vat_percent";
        public static final String INVOICE_ISSUER_NAME = "invoice_issuer_name";
        public static final String INVOICE_ISSUER_TAX_ID = "invoice_issuer_tax_id";
        public static final String INVOICE_ISSUER_ADDRESS = "invoice_issuer_address";
        public static final String WITHHOLDING_ENABLED = "withholding_enabled";
        public static final String WITHHOLDING_PERCENT = "withholding_percent";
        public static final String WITHHOLDING_BASE = "withholding_base";
        public static final String WALLET_MIN_WITHDRAWAL = "wallet_min_withdrawal";
        public static final String GRATUITY_COMMISSION_PERCENT = "gratuity_commission_percent";
        public static final String REFERRAL_REWARD_DAYS = "referral_reward_days";
        public static final String REFERRAL_REWARD_PERCENT = "referral_reward_percent";

        private Keys() {
        }
    }
}
