package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PerformanceDtos.BookingCounts;
import com.yougc.dto.PerformanceDtos.BrandPerformanceView;
import com.yougc.dto.PerformanceDtos.CampaignPerformanceRow;
import com.yougc.dto.PerformanceDtos.CreatorPerformanceView;
import com.yougc.dto.PerformanceDtos.PerformanceMoney;
import com.yougc.dto.PerformanceDtos.PerformanceMonth;
import com.yougc.dto.PerformanceDtos.PerformanceRating;
import com.yougc.dto.UgcDtos.CampaignInsightsView;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.UserType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.util.List;
import java.util.UUID;

/**
 * Tableaux de bord de performance d'une marque et d'un créateur : historique mensuel, avis et, pour la marque, comparaison
 * des campagnes UGC (ROI, CPM, engagement). Lecture seule : aucun montant n'est créé ni déplacé, et rien n'est jamais
 * additionné entre deux devises. Les chiffres d'une campagne viennent de {@link AnalyticsService#campaignInsights}, donc
 * identiques à l'écran de statistiques de la campagne.
 */
@Service
public class PerformanceService {

    /** Nombre maximal de campagnes comparées (les plus récentes). */
    static final int MAX_CAMPAIGNS = 24;

    /** Un paiement en attente ou échoué n'a rien engagé ; un paiement remboursé ne compte plus comme dépense. */
    private static final String ENGAGED = "('ESCROWED', 'PARTIALLY_RELEASED', 'RELEASED')";
    private static final String LAST_12_MONTHS = "date_trunc('month', now() AT TIME ZONE 'UTC') - interval '11 months'";

    private final JdbcClient jdbc;
    private final BrandProfileService brands;
    private final CreatorProfileService creators;
    private final AnalyticsService analytics;

    public PerformanceService(JdbcClient jdbc, BrandProfileService brands, CreatorProfileService creators, AnalyticsService analytics) {
        this.jdbc = jdbc;
        this.brands = brands;
        this.creators = creators;
        this.analytics = analytics;
    }

    // ------------------------------------------------------------------ marque

    @Transactional(readOnly = true)
    public BrandPerformanceView ofBrand(UUID brandUserId) {
        UUID brandId = brands.brandIdOf(brandUserId);
        BookingCounts bookings = jdbc.sql("""
                        SELECT count(*) AS total,
                               count(*) FILTER (WHERE status IN ('PENDING', 'CONFIRMED', 'IN_PROGRESS', 'DELIVERED')) AS active,
                               count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
                               count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled,
                               count(*) FILTER (WHERE status = 'DISPUTED') AS disputed
                        FROM bookings WHERE brand_id = :brand AND deleted_at IS NULL""")
                .param("brand", brandId)
                .query((rs, n) -> new BookingCounts(rs.getLong("total"), rs.getLong("active"), rs.getLong("completed"),
                        rs.getLong("cancelled"), rs.getLong("disputed")))
                .single();

        // Les paiements d'abonnement et de pourboire ne sont pas une dépense de production : booking ou campagne seulement.
        List<PerformanceMoney> spend = jdbc.sql("""
                        SELECT currency, sum(amount) AS amount FROM payments
                        WHERE brand_id = :brand AND deleted_at IS NULL AND status IN %s
                          AND (booking_id IS NOT NULL OR ugc_campaign_id IS NOT NULL)
                        GROUP BY currency ORDER BY currency""".formatted(ENGAGED))
                .param("brand", brandId)
                .query((rs, n) -> new PerformanceMoney(rs.getString("currency").trim(), rs.getBigDecimal("amount")))
                .list();

        List<PerformanceMonth> monthly = jdbc.sql("""
                        SELECT to_char(date_trunc('month', paid_at AT TIME ZONE 'UTC'), 'YYYY-MM') AS month, currency,
                               sum(amount) AS amount, count(*) AS n
                        FROM payments
                        WHERE brand_id = :brand AND deleted_at IS NULL AND status IN %s AND paid_at IS NOT NULL
                          AND (booking_id IS NOT NULL OR ugc_campaign_id IS NOT NULL)
                          AND (paid_at AT TIME ZONE 'UTC') >= %s
                        GROUP BY 1, currency ORDER BY 1, currency""".formatted(ENGAGED, LAST_12_MONTHS))
                .param("brand", brandId)
                .query((rs, n) -> new PerformanceMonth(rs.getString("month"), rs.getString("currency").trim(),
                        rs.getBigDecimal("amount"), rs.getLong("n")))
                .list();

        long campaignCount = jdbc.sql("SELECT count(*) FROM ugc_campaigns WHERE brand_id = :brand AND deleted_at IS NULL")
                .param("brand", brandId).query(Long.class).single();
        List<CampaignPerformanceRow> campaigns = campaignRows(brandUserId, brandId);

        List<BigDecimal> rois = campaigns.stream().map(CampaignPerformanceRow::roi).filter(r -> r != null).toList();
        BigDecimal averageRoi = rois.isEmpty() ? null
                : rois.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(rois.size()), 4, RoundingMode.HALF_UP);
        return new BrandPerformanceView(bookings, campaignCount, spend, ratingOf(brandUserId), monthly, campaigns, averageRoi);
    }

    private List<CampaignPerformanceRow> campaignRows(UUID brandUserId, UUID brandId) {
        record Head(UUID id, String name, CampaignStatus status, String currency, BigDecimal budget, Date start) {
        }
        List<Head> heads = jdbc.sql("""
                        SELECT id, name, status, currency, budget_total, start_date FROM ugc_campaigns
                        WHERE brand_id = :brand AND deleted_at IS NULL
                        ORDER BY created_at DESC, id LIMIT :limit""")
                .param("brand", brandId).param("limit", MAX_CAMPAIGNS)
                .query((rs, n) -> new Head(rs.getObject("id", UUID.class), rs.getString("name"),
                        CampaignStatus.valueOf(rs.getString("status")), rs.getString("currency").trim(),
                        rs.getBigDecimal("budget_total"), rs.getDate("start_date")))
                .list();
        Actor actor = new Actor(brandUserId, UserType.BRAND);
        return heads.stream().map(h -> {
            CampaignInsightsView i = analytics.campaignInsights(actor, h.id());
            return new CampaignPerformanceRow(h.id(), h.name(), h.status(), h.currency(), h.budget(),
                    h.start() == null ? null : h.start().toLocalDate(), i.creatorsTotal(), i.creatorsReporting(), i.views(),
                    i.creatorsReporting() == 0 ? null : i.engagementRate(), i.creatorsReporting() == 0 ? null : i.reportedSpend(),
                    i.cpm(), i.roi(), i.reachAchievedPercent());
        }).toList();
    }

    // ------------------------------------------------------------------ créateur

    @Transactional(readOnly = true)
    public CreatorPerformanceView ofCreator(UUID creatorUserId) {
        UUID creatorId = creators.creatorIdOf(creatorUserId);
        BookingCounts bookings = jdbc.sql("""
                        SELECT count(*) AS total,
                               count(*) FILTER (WHERE b.status IN ('CONFIRMED', 'IN_PROGRESS', 'DELIVERED')) AS active,
                               count(*) FILTER (WHERE b.status = 'COMPLETED') AS completed,
                               count(*) FILTER (WHERE b.status = 'CANCELLED') AS cancelled,
                               count(*) FILTER (WHERE b.status = 'DISPUTED') AS disputed
                        FROM booking_members m JOIN bookings b ON b.id = m.booking_id
                        WHERE m.creator_id = :creator AND m.invite_status = 'ACCEPTED' AND b.deleted_at IS NULL""")
                .param("creator", creatorId)
                .query((rs, n) -> new BookingCounts(rs.getLong("total"), rs.getLong("active"), rs.getLong("completed"),
                        rs.getLong("cancelled"), rs.getLong("disputed")))
                .single();

        long campaignsDone = jdbc.sql("""
                        SELECT count(*) FROM campaign_creators
                        WHERE creator_id = :creator AND deleted_at IS NULL AND status IN ('DELIVERED', 'PAID')""")
                .param("creator", creatorId).query(Long.class).single();

        String net = "(s.amount - s.platform_fee - s.withholding_amount)";
        List<PerformanceMoney> total = jdbc.sql("""
                        SELECT p.currency, sum(%s) AS amount FROM payment_splits s JOIN payments p ON p.id = s.payment_id
                        WHERE s.creator_id = :creator AND s.status = 'RELEASED' AND s.deleted_at IS NULL
                        GROUP BY p.currency ORDER BY p.currency""".formatted(net))
                .param("creator", creatorId)
                .query((rs, n) -> new PerformanceMoney(rs.getString("currency").trim(), rs.getBigDecimal("amount")))
                .list();

        List<PerformanceMonth> monthly = jdbc.sql("""
                        SELECT to_char(date_trunc('month', s.released_at AT TIME ZONE 'UTC'), 'YYYY-MM') AS month, p.currency,
                               sum(%s) AS amount, count(*) AS n
                        FROM payment_splits s JOIN payments p ON p.id = s.payment_id
                        WHERE s.creator_id = :creator AND s.status = 'RELEASED' AND s.deleted_at IS NULL
                          AND s.released_at IS NOT NULL AND (s.released_at AT TIME ZONE 'UTC') >= %s
                        GROUP BY 1, p.currency ORDER BY 1, p.currency""".formatted(net, LAST_12_MONTHS))
                .param("creator", creatorId)
                .query((rs, n) -> new PerformanceMonth(rs.getString("month"), rs.getString("currency").trim(),
                        rs.getBigDecimal("amount"), rs.getLong("n")))
                .list();

        // Dernière mesure de chaque contenu : vues cumulées et engagement moyen (interactions / vues, comme la campagne).
        record Reach(long views, long interactions, long measured) {
        }
        Reach reach = jdbc.sql("""
                        SELECT coalesce(sum(i.views), 0) AS views,
                               coalesce(sum(i.likes + i.comments + i.shares + i.saves), 0) AS interactions, count(*) AS measured
                        FROM campaign_creators cc
                        JOIN LATERAL (SELECT * FROM ugc_insights x WHERE x.campaign_creator_id = cc.id AND x.deleted_at IS NULL
                                      ORDER BY x.fetched_at DESC, x.id LIMIT 1) i ON TRUE
                        WHERE cc.creator_id = :creator AND cc.deleted_at IS NULL""")
                .param("creator", creatorId)
                .query((rs, n) -> new Reach(rs.getLong("views"), rs.getLong("interactions"), rs.getLong("measured")))
                .single();
        BigDecimal engagement = reach.measured() == 0 ? null : AnalyticsService.engagement(reach.interactions(), reach.views());
        return new CreatorPerformanceView(bookings, campaignsDone, total, ratingOf(creatorUserId), monthly, reach.views(), engagement);
    }

    // ------------------------------------------------------------------ commun

    private PerformanceRating ratingOf(UUID userId) {
        return jdbc.sql("SELECT avg(rating) AS average, count(*) AS n FROM reviews WHERE reviewee_id = :user AND deleted_at IS NULL")
                .param("user", userId)
                .query((rs, n) -> {
                    long count = rs.getLong("n");
                    BigDecimal average = count == 0 ? null : rs.getBigDecimal("average").setScale(1, RoundingMode.HALF_UP);
                    return new PerformanceRating(average, count);
                })
                .single();
    }
}
