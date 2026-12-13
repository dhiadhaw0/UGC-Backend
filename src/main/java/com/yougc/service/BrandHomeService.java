package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.BrandHomeDtos.BrandHomeView;
import com.yougc.dto.BrandHomeDtos.BrandTodoCounts;
import com.yougc.dto.BrandHomeDtos.HomeBestContent;
import com.yougc.dto.BrandHomeDtos.HomeLiveCampaign;
import com.yougc.dto.BrandHomeDtos.HomeNextDeadline;
import com.yougc.dto.PerformanceDtos.PerformanceMoney;
import com.yougc.dto.UgcDtos.CampaignDashboardView;
import com.yougc.dto.UgcDtos.CampaignInsightsView;
import com.yougc.dto.MeetingDtos.CalendarItemView;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.FileScanStatus;
import com.yougc.enums.UserType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Synthèse de l'accueil d'une marque : ce qui l'attend, la prochaine échéance, les fonds en séquestre, la campagne en cours
 * et son meilleur contenu. Lecture seule : aucun montant n'est créé ni déplacé, et rien n'est additionné entre deux devises.
 * Chaque compteur reprend la règle de l'écran qu'il ouvre ; la campagne et le calendrier viennent de leurs services, donc les
 * chiffres sont ceux des écrans détaillés.
 */
@Service
public class BrandHomeService {

    /** Part du budget engagée à partir de laquelle la marque est alertée. */
    static final int BUDGET_ALERT_PERCENT = 80;
    /** Jours de calendrier parcourus pour trouver la prochaine échéance (fenêtre maximale du calendrier). */
    static final int DEADLINE_WINDOW_DAYS = 62;

    private final JdbcClient jdbc;
    private final BrandProfileService brands;
    private final CalendarService calendar;
    private final UgcCampaignService campaigns;
    private final AnalyticsService analytics;
    private final FileService files;
    private final Clock clock;

    public BrandHomeService(JdbcClient jdbc, BrandProfileService brands, CalendarService calendar, UgcCampaignService campaigns,
                            AnalyticsService analytics, FileService files, Clock clock) {
        this.jdbc = jdbc;
        this.brands = brands;
        this.calendar = calendar;
        this.campaigns = campaigns;
        this.analytics = analytics;
        this.files = files;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BrandHomeView of(UUID brandUserId) {
        UUID brandId = brands.brandIdOf(brandUserId);
        Actor actor = new Actor(brandUserId, UserType.BRAND);
        Instant now = clock.instant();

        List<PerformanceMoney> escrow = jdbc.sql("""
                        SELECT p.currency, sum(s.amount) AS amount
                        FROM payments p JOIN payment_splits s ON s.payment_id = p.id
                        WHERE p.brand_id = :brand AND p.deleted_at IS NULL AND s.deleted_at IS NULL
                          AND p.status IN ('ESCROWED', 'PARTIALLY_RELEASED') AND s.status = 'PENDING'
                          AND (p.booking_id IS NOT NULL OR p.ugc_campaign_id IS NOT NULL)
                        GROUP BY p.currency ORDER BY p.currency""")
                .param("brand", brandId)
                .query((rs, n) -> new PerformanceMoney(rs.getString("currency").trim(), rs.getBigDecimal("amount")))
                .list();
        long escrowPayments = jdbc.sql("""
                        SELECT count(DISTINCT p.id)
                        FROM payments p JOIN payment_splits s ON s.payment_id = p.id
                        WHERE p.brand_id = :brand AND p.deleted_at IS NULL AND s.deleted_at IS NULL
                          AND p.status IN ('ESCROWED', 'PARTIALLY_RELEASED') AND s.status = 'PENDING'
                          AND (p.booking_id IS NOT NULL OR p.ugc_campaign_id IS NOT NULL)""")
                .param("brand", brandId).query(Long.class).single();

        return new BrandHomeView(todo(brandId, now), nextDeadline(actor, now), escrow, escrowPayments,
                liveCampaign(actor, brandId), bestContent(brandId));
    }

    // ------------------------------------------------------------------ à faire

    private BrandTodoCounts todo(UUID brandId, Instant now) {
        long deliveries = count("""
                SELECT count(*) FROM deliveries d JOIN bookings b ON b.id = d.booking_id
                WHERE b.brand_id = :brand AND b.deleted_at IS NULL AND d.deleted_at IS NULL
                  AND d.status IN ('UPLOADED', 'UNDER_REVIEW')""", brandId);
        long contents = count("""
                SELECT count(*) FROM ugc_deliverables d
                JOIN campaign_creators cc ON cc.id = d.campaign_creator_id
                JOIN ugc_campaigns c ON c.id = cc.campaign_id
                WHERE c.brand_id = :brand AND c.deleted_at IS NULL AND cc.deleted_at IS NULL AND d.deleted_at IS NULL
                  AND d.status = 'PENDING' AND d.type <> 'RAW'""", brandId);
        long applications = count("""
                SELECT count(*) FROM job_applications a JOIN job_posts j ON j.id = a.job_id
                WHERE j.brand_id = :brand AND j.deleted_at IS NULL AND a.deleted_at IS NULL
                  AND j.status = 'OPEN' AND a.status IN ('SUBMITTED', 'SHORTLISTED')""", brandId);
        long quotes = jdbc.sql("""
                        SELECT count(*) FROM quotes
                        WHERE brand_id = :brand AND deleted_at IS NULL AND status = 'OFFERED'
                          AND (offer_expires_at IS NULL OR offer_expires_at > :now)""")
                .param("brand", brandId).param("now", java.sql.Timestamp.from(now)).query(Long.class).single();
        // Même règle que le bouton « Payer » : réservation en attente, au moins un membre accepté, personne à attendre, aucun poste vacant.
        long toPay = count("""
                SELECT count(*) FROM bookings b
                WHERE b.brand_id = :brand AND b.deleted_at IS NULL AND b.status = 'PENDING'
                  AND EXISTS (SELECT 1 FROM booking_members m WHERE m.booking_id = b.id AND m.deleted_at IS NULL
                              AND m.invite_status = 'ACCEPTED')
                  AND NOT EXISTS (SELECT 1 FROM booking_members m WHERE m.booking_id = b.id AND m.deleted_at IS NULL
                                  AND (m.invite_status = 'INVITED'
                                       OR (m.invite_status IN ('DECLINED', 'EXPIRED') AND m.replaced_by_member_id IS NULL)))""", brandId);
        long contracts = count("""
                SELECT count(*) FROM booking_contracts c JOIN bookings b ON b.id = c.booking_id
                WHERE b.brand_id = :brand AND b.deleted_at IS NULL AND c.deleted_at IS NULL AND c.status = 'DRAFT'
                  AND b.status NOT IN ('CANCELLED', 'COMPLETED', 'DISPUTED')""", brandId);
        long meetings = jdbc.sql("""
                        SELECT count(*) FROM project_meetings m JOIN bookings b ON b.id = m.booking_id
                        WHERE b.brand_id = :brand AND b.deleted_at IS NULL AND m.deleted_at IS NULL AND m.status = 'SCHEDULED'
                          AND b.status <> 'CANCELLED' AND m.starts_at >= :from AND m.starts_at < :to""")
                .param("brand", brandId)
                .param("from", java.sql.Timestamp.from(now))
                .param("to", java.sql.Timestamp.from(now.plus(24, ChronoUnit.HOURS)))
                .query(Long.class).single();
        return new BrandTodoCounts(deliveries, contents, applications, quotes, toPay, contracts, meetings);
    }

    private long count(String sql, UUID brandId) {
        return jdbc.sql(sql).param("brand", brandId).query(Long.class).single();
    }

    // ------------------------------------------------------------------ prochaine échéance

    /** Première ligne du calendrier qui n'est pas passée : un rendez-vous compte à son heure, une échéance à son jour (UTC). */
    private HomeNextDeadline nextDeadline(Actor actor, Instant now) {
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        for (CalendarItemView item : calendar.ofUser(actor, today, today.plusDays(DEADLINE_WINDOW_DAYS), 0)) {
            boolean upcoming = item.startsAt() != null ? !item.startsAt().isBefore(now) : !item.date().isBefore(today);
            if (upcoming) {
                return new HomeNextDeadline(item.kind(), item.id(), item.bookingId(), item.bookingTitle(), item.title(), item.date(),
                        item.startsAt());
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ campagne en cours

    private HomeLiveCampaign liveCampaign(Actor actor, UUID brandId) {
        UUID id = jdbc.sql("""
                        SELECT id FROM ugc_campaigns
                        WHERE brand_id = :brand AND deleted_at IS NULL AND status IN ('ACTIVE', 'REVIEWING')
                        ORDER BY coalesce(activated_at, created_at) DESC, id LIMIT 1""")
                .param("brand", brandId).query(UUID.class).optional().orElse(null);
        if (id == null) {
            return null;
        }
        CampaignDashboardView d = campaigns.dashboard(actor, id);
        CampaignInsightsView i = analytics.campaignInsights(actor, id);
        record Head(String name, String currency) {
        }
        Head head = jdbc.sql("SELECT name, currency FROM ugc_campaigns WHERE id = :id")
                .param("id", id).query((rs, n) -> new Head(rs.getString("name"), rs.getString("currency").trim())).single();

        BigDecimal budget = d.budgetTotal();
        BigDecimal committed = d.committedAmount();
        int percent = budget.signum() <= 0 ? 0
                : committed.multiply(BigDecimal.valueOf(100)).divide(budget, 0, RoundingMode.DOWN).intValue();
        boolean alert = budget.signum() > 0
                && committed.multiply(BigDecimal.valueOf(100)).compareTo(budget.multiply(BigDecimal.valueOf(BUDGET_ALERT_PERCENT))) >= 0;
        int delivered = (int) (d.creatorsByStatus().getOrDefault(CreatorCampaignStatus.DELIVERED.name(), 0L)
                + d.creatorsByStatus().getOrDefault(CreatorCampaignStatus.PAID.name(), 0L));
        boolean measured = i.creatorsReporting() > 0;
        return new HomeLiveCampaign(id, head.name(), d.status(), head.currency(), budget, committed, percent, alert,
                d.expectedCreators(), delivered, i.creatorsReporting(), i.views(), measured ? i.roi() : null,
                measured ? i.engagementRate() : null);
    }

    // ------------------------------------------------------------------ meilleur contenu

    private HomeBestContent bestContent(UUID brandId) {
        record Top(UUID campaignId, String campaignName, UUID campaignCreatorId, String creator, long views, BigDecimal engagement,
                   String postUrl) {
        }
        Top top = jdbc.sql("""
                        SELECT c.id AS campaign_id, c.name AS campaign_name, cc.id AS cc_id, cr.display_name, i.views,
                               i.engagement_rate, i.post_url
                        FROM ugc_campaigns c
                        JOIN campaign_creators cc ON cc.campaign_id = c.id AND cc.deleted_at IS NULL
                             AND cc.status IN ('ACCEPTED', 'DELIVERED', 'PAID')
                        JOIN creators cr ON cr.id = cc.creator_id
                        JOIN LATERAL (SELECT * FROM ugc_insights x WHERE x.campaign_creator_id = cc.id AND x.deleted_at IS NULL
                                      ORDER BY x.fetched_at DESC, x.id LIMIT 1) i ON TRUE
                        WHERE c.brand_id = :brand AND c.deleted_at IS NULL
                        ORDER BY i.views DESC, cc.id LIMIT 1""")
                .param("brand", brandId)
                .query((rs, n) -> new Top(rs.getObject("campaign_id", UUID.class), rs.getString("campaign_name"),
                        rs.getObject("cc_id", UUID.class), rs.getString("display_name"), rs.getLong("views"),
                        rs.getBigDecimal("engagement_rate"), rs.getString("post_url")))
                .optional().orElse(null);
        if (top == null) {
            return null;
        }
        String thumbnail = jdbc.sql("""
                        SELECT storage_key FROM ugc_deliverables
                        WHERE campaign_creator_id = :cc AND deleted_at IS NULL AND media_type = 'IMAGE'
                          AND status = 'APPROVED' AND type <> 'RAW'
                        ORDER BY (type = 'FINAL') DESC, uploaded_at DESC, id LIMIT 1""")
                .param("cc", top.campaignCreatorId()).query(String.class).optional()
                .map(key -> {
                    FileScanStatus scan = files.statuses(List.of(key)).get(key);
                    return files.downloadUrl(key, scan);
                }).orElse(null);
        return new HomeBestContent(top.campaignId(), top.campaignName(), top.campaignCreatorId(), top.creator(), top.views(),
                top.engagement(), top.postUrl(), thumbnail);
    }
}
