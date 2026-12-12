package com.yougc.service;

import com.yougc.util.Currencies;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.UUID;

/**
 * <b>Seule source</b> du taux de commission d'une marque (E4). Le taux est celui de sa formule d'abonnement tant que
 * la période payée court ; sinon c'est le réglage {@code platform_fee_percent}. Le taux d'un paiement est lu <b>une fois</b>,
 * à la création du paiement, puis gelé sur lui ({@code payments.fee_percent}) : la libération ne relit plus le réglage.
 */
@Service
public class CommissionService {

    private final JdbcClient jdbc;
    private final PlatformSettingsService settings;
    private final Clock clock;

    public CommissionService(JdbcClient jdbc, PlatformSettingsService settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    /** Commission standard (%), sans formule. */
    public BigDecimal standardPercent() {
        return settings.getDecimal(PlatformSettingsService.Keys.PLATFORM_FEE_PERCENT);
    }

    /**
     * Commission (%) qui s'applique aujourd'hui aux paiements de cette marque : la base (formule d'abonnement active, sinon
     * standard), ramenée au plus bas des remises accordées (codes promo, parrainage — F-4) en cours. Jamais cumulées, jamais
     * au-dessus de la base.
     */
    public BigDecimal percentFor(UUID brandId) {
        BigDecimal base = basePercentFor(brandId);
        BigDecimal reward = jdbc.sql("""
                        SELECT min(commission_percent) FROM commission_grants
                         WHERE brand_id = :brand AND starts_at <= :now AND ends_at > :now""")
                .param("brand", brandId).param("now", java.sql.Timestamp.from(clock.instant()))
                .query(BigDecimal.class).optional().orElse(null);
        return reward == null ? base : base.min(reward);
    }

    /** Taux sans remise : formule d'abonnement active, sinon standard. */
    public BigDecimal basePercentFor(UUID brandId) {
        return jdbc.sql("""
                        SELECT commission_percent FROM brand_subscriptions
                         WHERE brand_id = :brand AND status = 'ACTIVE' AND period_start <= :now AND period_end > :now
                         ORDER BY period_start DESC LIMIT 1""")
                .param("brand", brandId).param("now", java.sql.Timestamp.from(clock.instant()))
                .query(BigDecimal.class).optional().orElseGet(this::standardPercent);
    }

    /** Commission d'un montant au taux donné, arrondie à la précision de la devise. */
    public BigDecimal feeOf(BigDecimal amount, String currency, BigDecimal percent) {
        return amount.multiply(percent).divide(BigDecimal.valueOf(100), Currencies.decimals(currency), RoundingMode.HALF_UP);
    }
}
