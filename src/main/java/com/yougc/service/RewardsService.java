package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.RewardDtos.MyRewardsView;
import com.yougc.dto.RewardDtos.PromoCodeRequest;
import com.yougc.dto.RewardDtos.PromoCodeView;
import com.yougc.dto.RewardDtos.ReferralRow;
import com.yougc.dto.RewardDtos.ReferralSummary;
import com.yougc.dto.RewardDtos.RewardGrantView;
import com.yougc.enums.NotificationType;
import com.yougc.enums.ReferralStatus;
import com.yougc.enums.RewardSource;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Codes promo et parrainage de marques (F-4). Le seul effet est une <b>remise de commission</b>, financée par la
 * plateforme : une ligne de {@code commission_grants} (taux et période copiés à l'octroi) que {@link CommissionService}
 * prend en compte à la création d'un paiement. Aucun argent n'est versé, crédité ni déplacé ici.
 */
@Service
public class RewardsService {

    private static final Logger log = LoggerFactory.getLogger(RewardsService.class);
    /** Sans 0/O/1/I/L : un code de parrainage se dicte et se recopie. */
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int REFERRAL_CODE_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final AuditService audit;
    private final NotificationService notifications;
    private final PlatformSettingsService settings;
    private final CommissionService commission;
    private final Clock clock;

    public RewardsService(JdbcClient jdbc, AuditService audit, NotificationService notifications,
                          PlatformSettingsService settings, CommissionService commission, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
        this.settings = settings;
        this.commission = commission;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ marque : mes avantages

    @Transactional
    public MyRewardsView mine(Actor actor) {
        UUID brandId = brandOf(actor);
        return view(brandId);
    }

    private MyRewardsView view(UUID brandId) {
        Timestamp now = now();
        List<RewardGrantView> grants = jdbc.sql("""
                        SELECT id, source, commission_percent, starts_at, ends_at,
                               (starts_at <= :now AND ends_at > :now) AS active
                          FROM commission_grants WHERE brand_id = :b ORDER BY ends_at DESC LIMIT 20""")
                .param("b", brandId).param("now", now)
                .query((rs, n) -> new RewardGrantView(rs.getObject("id", UUID.class), RewardSource.valueOf(rs.getString("source")),
                        rs.getBigDecimal("commission_percent"), rs.getTimestamp("starts_at").toInstant(),
                        rs.getTimestamp("ends_at").toInstant(), rs.getBoolean("active")))
                .list();
        return new MyRewardsView(commission.percentFor(brandId), commission.standardPercent(), grants, referralSummary(brandId));
    }

    private ReferralSummary referralSummary(UUID brandId) {
        String code = ensureReferralCode(brandId);
        boolean referred = count("SELECT count(*) FROM referrals WHERE referred_brand_id = :b", "b", brandId) > 0;
        long referredCount = count("SELECT count(*) FROM referrals WHERE referrer_brand_id = :b", "b", brandId);
        long rewarded = count("SELECT count(*) FROM referrals WHERE referrer_brand_id = :b AND status = 'REWARDED'", "b", brandId);
        int days = settings.getInt(PlatformSettingsService.Keys.REFERRAL_REWARD_DAYS);
        return new ReferralSummary(code, referred, days > 0, settings.getDecimal(PlatformSettingsService.Keys.REFERRAL_REWARD_PERCENT),
                days, referredCount, rewarded);
    }

    // ------------------------------------------------------------------ marque : code promo

    /**
     * Active un code promo : une remise de commission de {@code duration_days} jours au taux du code, copiés ici. Un code ne
     * sert qu'une fois par marque ; le plafond d'utilisations est compté sous verrou (pas de dépassement en concurrence).
     */
    @Transactional
    public MyRewardsView redeem(Actor actor, String rawCode) {
        UUID brandId = brandOf(actor);
        String code = rawCode.trim();
        PromoRow promo = jdbc.sql("""
                        SELECT id, commission_percent, duration_days, valid_from, valid_until, max_redemptions, active
                          FROM promo_codes WHERE upper(code) = upper(:c) FOR UPDATE""")
                .param("c", code)
                .query((rs, n) -> new PromoRow(rs.getObject("id", UUID.class), rs.getBigDecimal("commission_percent"),
                        rs.getInt("duration_days"), instant(rs.getTimestamp("valid_from")), instant(rs.getTimestamp("valid_until")),
                        (Integer) rs.getObject("max_redemptions"), rs.getBoolean("active")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROMO_CODE_NOT_FOUND", "Unknown promo code"));
        Instant now = clock.instant();
        if (!promo.active() || (promo.validFrom() != null && promo.validFrom().isAfter(now))
                || (promo.validUntil() != null && !promo.validUntil().isAfter(now))) {
            throw new ConflictException("PROMO_CODE_NOT_AVAILABLE", "This promo code is not available");
        }
        if (count("SELECT count(*) FROM commission_grants WHERE promo_code_id = :p AND brand_id = :b", "p", promo.id(), "b", brandId) > 0) {
            throw new ConflictException("PROMO_CODE_ALREADY_USED", "This brand already used this promo code");
        }
        if (promo.maxRedemptions() != null
                && count("SELECT count(*) FROM commission_grants WHERE promo_code_id = :p", "p", promo.id()) >= promo.maxRedemptions()) {
            throw new ConflictException("PROMO_CODE_EXHAUSTED", "This promo code has reached its limit");
        }
        jdbc.sql("""
                        INSERT INTO commission_grants (brand_id, source, promo_code_id, commission_percent, starts_at, ends_at)
                        VALUES (:b, 'PROMO', :p, :percent, :start, :end)""")
                .param("b", brandId).param("p", promo.id()).param("percent", promo.percent())
                .param("start", Timestamp.from(now)).param("end", Timestamp.from(now.plus(promo.durationDays(), ChronoUnit.DAYS)))
                .update();
        return view(brandId);
    }

    // ------------------------------------------------------------------ marque : parrainage

    /**
     * Rattache la marque à son parrain avec le code de celui-ci. Seulement avant le premier paiement de la marque (un parrainage
     * ne se déclare pas après coup), jamais avec son propre code, une seule fois.
     */
    @Transactional
    public MyRewardsView applyReferral(Actor actor, String rawCode) {
        UUID brandId = brandOf(actor);
        UUID referrer = jdbc.sql("SELECT id FROM brands WHERE referral_code = :c AND deleted_at IS NULL")
                .param("c", rawCode.trim().toUpperCase()).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REFERRAL_CODE_NOT_FOUND", "Unknown referral code"));
        if (referrer.equals(brandId)) {
            throw new BusinessRuleException("REFERRAL_OWN_CODE", "A brand cannot use its own referral code");
        }
        if (count("SELECT count(*) FROM referrals WHERE referred_brand_id = :b", "b", brandId) > 0) {
            throw new ConflictException("REFERRAL_ALREADY_APPLIED", "This brand already has a referrer");
        }
        if (count("SELECT count(*) FROM payments WHERE brand_id = :b AND paid_at IS NOT NULL", "b", brandId) > 0) {
            throw new ConflictException("REFERRAL_TOO_LATE", "A referral code must be entered before the first payment");
        }
        jdbc.sql("INSERT INTO referrals (referrer_brand_id, referred_brand_id) VALUES (:r, :b)")
                .param("r", referrer).param("b", brandId).update();
        return view(brandId);
    }

    /**
     * Appelée après le commit du premier paiement en séquestre d'une marque. Si cette marque a un parrainage en attente et que
     * la récompense est configurée, parrain et filleul reçoivent chacun la remise. Jamais bloquante pour le paiement (appelée
     * par un écouteur après commit, dans sa propre transaction) ; idempotente (une récompense par marque et par parrainage).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBrandPaid(UUID brandId) {
        int days = settings.getInt(PlatformSettingsService.Keys.REFERRAL_REWARD_DAYS);
        if (days <= 0) {
            return;
        }
        UUID referralId = jdbc.sql("SELECT id FROM referrals WHERE referred_brand_id = :b AND status = 'PENDING' FOR UPDATE")
                .param("b", brandId).query(UUID.class).optional().orElse(null);
        if (referralId == null) {
            return;
        }
        UUID referrer = jdbc.sql("SELECT referrer_brand_id FROM referrals WHERE id = :id").param("id", referralId)
                .query(UUID.class).single();
        BigDecimal percent = settings.getDecimal(PlatformSettingsService.Keys.REFERRAL_REWARD_PERCENT);
        Instant now = clock.instant();
        for (UUID target : List.of(referrer, brandId)) {
            jdbc.sql("""
                            INSERT INTO commission_grants (brand_id, source, referral_id, commission_percent, starts_at, ends_at)
                            VALUES (:b, 'REFERRAL', :r, :percent, :start, :end) ON CONFLICT DO NOTHING""")
                    .param("b", target).param("r", referralId).param("percent", percent)
                    .param("start", Timestamp.from(now)).param("end", Timestamp.from(now.plus(days, ChronoUnit.DAYS))).update();
        }
        jdbc.sql("UPDATE referrals SET status = 'REWARDED', rewarded_at = :now, updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now)).param("id", referralId).update();
        for (UUID target : List.of(referrer, brandId)) {
            userOf(target).ifPresent(userId -> notifications.notify(userId, NotificationType.REFERRAL_REWARDED, "", Map.of()));
        }
        log.info("Referral {} rewarded", referralId);
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<PromoCodeView> promoCodes(Actor actor) {
        requireAdmin(actor);
        return jdbc.sql(PROMO_SELECT + " ORDER BY p.active DESC, p.created_at DESC").query(RewardsService::mapPromo).list();
    }

    @Transactional
    public PromoCodeView createPromo(Actor actor, PromoCodeRequest request) {
        requireAdmin(actor);
        checkWindow(request);
        String code = request.code().trim().toUpperCase();
        if (count("SELECT count(*) FROM promo_codes WHERE upper(code) = :c", "c", code) > 0) {
            throw new ConflictException("PROMO_CODE_TAKEN", "A promo code " + code + " already exists");
        }
        UUID id = jdbc.sql("""
                        INSERT INTO promo_codes (code, name, commission_percent, duration_days, valid_from, valid_until, max_redemptions, active)
                        VALUES (:code, :name, :percent, :days, :from, :until, :max, :active) RETURNING id""")
                .param("code", code).param("name", request.name().trim()).param("percent", request.commissionPercent())
                .param("days", request.durationDays()).param("from", ts(request.validFrom())).param("until", ts(request.validUntil()))
                .param("max", request.maxRedemptions()).param("active", request.active() == null || request.active())
                .query(UUID.class).single();
        audit.record(actor.userId(), "PROMO_CODE_CREATED", "PromoCode", id, null,
                Map.of("code", code, "commissionPercent", request.commissionPercent().toPlainString(),
                        "durationDays", String.valueOf(request.durationDays())));
        return promo(id);
    }

    /** Modifie un code (jamais le code lui-même) ; les remises déjà accordées gardent leur taux et leur période. */
    @Transactional
    public PromoCodeView updatePromo(Actor actor, UUID promoId, PromoCodeRequest request) {
        requireAdmin(actor);
        checkWindow(request);
        PromoCodeView before = promo(promoId);
        jdbc.sql("""
                        UPDATE promo_codes SET name = :name, commission_percent = :percent, duration_days = :days,
                               valid_from = :from, valid_until = :until, max_redemptions = :max, active = :active, updated_at = now()
                         WHERE id = :id""")
                .param("name", request.name().trim()).param("percent", request.commissionPercent())
                .param("days", request.durationDays()).param("from", ts(request.validFrom())).param("until", ts(request.validUntil()))
                .param("max", request.maxRedemptions()).param("active", request.active() == null || request.active())
                .param("id", promoId).update();
        audit.record(actor.userId(), "PROMO_CODE_UPDATED", "PromoCode", promoId,
                Map.of("commissionPercent", before.commissionPercent().toPlainString(), "active", String.valueOf(before.active())),
                Map.of("commissionPercent", request.commissionPercent().toPlainString(),
                        "active", String.valueOf(request.active() == null || request.active())));
        return promo(promoId);
    }

    @Transactional(readOnly = true)
    public List<ReferralRow> referrals(Actor actor) {
        requireAdmin(actor);
        return jdbc.sql("""
                        SELECT r.id, a.company_name AS referrer, b.company_name AS referred, r.status, r.created_at, r.rewarded_at
                          FROM referrals r JOIN brands a ON a.id = r.referrer_brand_id JOIN brands b ON b.id = r.referred_brand_id
                         ORDER BY r.created_at DESC LIMIT 100""")
                .query((rs, n) -> new ReferralRow(rs.getObject("id", UUID.class), rs.getString("referrer"), rs.getString("referred"),
                        ReferralStatus.valueOf(rs.getString("status")), rs.getTimestamp("created_at").toInstant(),
                        instant(rs.getTimestamp("rewarded_at"))))
                .list();
    }

    /** Contrôle des réglages de parrainage (appelé par l'admin avant d'écrire). */
    public void validateSetting(String key, String value) {
        switch (key) {
            case PlatformSettingsService.Keys.REFERRAL_REWARD_DAYS -> {
                BigDecimal d = parse(key, value);
                if (d.signum() < 0 || d.compareTo(BigDecimal.valueOf(365)) > 0 || d.stripTrailingZeros().scale() > 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be a whole number between 0 and 365");
                }
            }
            case PlatformSettingsService.Keys.REFERRAL_REWARD_PERCENT -> {
                BigDecimal p = parse(key, value);
                if (p.signum() < 0 || p.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be between 0 and 100");
                }
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ interne

    private static final String PROMO_SELECT = """
            SELECT p.id, p.code, p.name, p.commission_percent, p.duration_days, p.valid_from, p.valid_until, p.max_redemptions, p.active,
                   (SELECT count(*) FROM commission_grants g WHERE g.promo_code_id = p.id) AS redemptions
              FROM promo_codes p""";

    private PromoCodeView promo(UUID id) {
        return jdbc.sql(PROMO_SELECT + " WHERE p.id = :id").param("id", id).query(RewardsService::mapPromo).optional()
                .orElseThrow(() -> new ResourceNotFoundException("promo code", id));
    }

    private static PromoCodeView mapPromo(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new PromoCodeView(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getBigDecimal("commission_percent"), rs.getInt("duration_days"), instant(rs.getTimestamp("valid_from")),
                instant(rs.getTimestamp("valid_until")), (Integer) rs.getObject("max_redemptions"), rs.getLong("redemptions"),
                rs.getBoolean("active"));
    }

    private String ensureReferralCode(UUID brandId) {
        String existing = jdbc.sql("SELECT referral_code FROM brands WHERE id = :id").param("id", brandId)
                .query(String.class).optional().orElse(null);
        if (existing != null) {
            return existing;
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = randomCode();
            int rows = jdbc.sql("""
                            UPDATE brands SET referral_code = :c
                             WHERE id = :id AND referral_code IS NULL
                               AND NOT EXISTS (SELECT 1 FROM brands o WHERE o.referral_code = :c)""")
                    .param("c", candidate).param("id", brandId).update();
            if (rows == 1) {
                return candidate;
            }
            // une autre requête a déjà posé le code de cette marque : on le relit
            String now = jdbc.sql("SELECT referral_code FROM brands WHERE id = :id").param("id", brandId)
                    .query(String.class).optional().orElse(null);
            if (now != null) {
                return now;
            }
        }
        throw new IllegalStateException("Could not generate a referral code");
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(REFERRAL_CODE_LENGTH);
        for (int i = 0; i < REFERRAL_CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private UUID brandOf(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand has offers and referrals");
        }
        return jdbc.sql("SELECT id FROM brands WHERE user_id = :u AND deleted_at IS NULL").param("u", actor.userId())
                .query(UUID.class).optional().orElseThrow(() -> new ResourceNotFoundException("brand profile", actor.userId()));
    }

    private java.util.Optional<UUID> userOf(UUID brandId) {
        return jdbc.sql("SELECT user_id FROM brands WHERE id = :id").param("id", brandId).query(UUID.class).optional();
    }

    /** Compte avec des paramètres nommés donnés par paires (nom, valeur). */
    private long count(String sql, Object... nameValuePairs) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (int i = 0; i < nameValuePairs.length; i += 2) {
            spec = spec.param((String) nameValuePairs[i], nameValuePairs[i + 1]);
        }
        return spec.query(Long.class).single();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static void checkWindow(PromoCodeRequest r) {
        if (r.validFrom() != null && r.validUntil() != null && !r.validUntil().isAfter(r.validFrom())) {
            throw new BusinessRuleException("PROMO_WINDOW_INVALID", "validUntil must be after validFrom");
        }
    }

    private static void requireAdmin(Actor actor) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator manages promo codes");
        }
    }

    private static BigDecimal parse(String key, String value) {
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be a number");
        }
    }

    private record PromoRow(UUID id, BigDecimal percent, int durationDays, Instant validFrom, Instant validUntil,
                            Integer maxRedemptions, boolean active) {
    }
}
