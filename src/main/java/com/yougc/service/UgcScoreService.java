package com.yougc.service;

import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.entity.UgcDeliverable;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.UgcCreatorProfileRepository;
import com.yougc.repository.UgcDeliverableRepository;
import com.yougc.repository.UgcInsightRepository;
import com.yougc.util.BrandFitFormula;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Scores d'un créateur UGC, recalculés après chaque réponse à une offre et chaque contenu FINAL approuvé, avec un
 * historique ({@code creator_score_history}) :
 * <ul>
 *   <li>fiabilité = 100 − 10 × retards − 5 × refus (plancher 0) — même formule que le Brand Fit ;</li>
 *   <li>taux d'acceptation = offres acceptées ÷ offres répondues ;</li>
 *   <li>performance = 70 % d'engagement (10 % = excellent) + 30 % de note moyenne (15 points tant qu'il n'y a pas d'avis) ;</li>
 *   <li>délai moyen de livraison, en jours, depuis le début du délai (réception du produit ou activation).</li>
 * </ul>
 */
@Service
public class UgcScoreService {

    private static final Set<CreatorCampaignStatus> ACCEPTED = EnumSet.of(CreatorCampaignStatus.ACCEPTED,
            CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);
    private static final Set<CreatorCampaignStatus> DONE = EnumSet.of(CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);

    private final UgcCreatorProfileRepository profiles;
    private final CreatorRepository creators;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcDeliverableRepository deliverables;
    private final UgcInsightRepository insights;
    private final PlatformSettingsService settings;
    private final JdbcClient jdbc;
    private final Clock clock;

    public UgcScoreService(UgcCreatorProfileRepository profiles, CreatorRepository creators, CampaignCreatorRepository campaignCreators,
                           UgcDeliverableRepository deliverables, UgcInsightRepository insights, PlatformSettingsService settings, JdbcClient jdbc, Clock clock) {
        this.profiles = profiles;
        this.creators = creators;
        this.campaignCreators = campaignCreators;
        this.deliverables = deliverables;
        this.insights = insights;
        this.settings = settings;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @param creatorId identifiant du créateur (table creators) */
    @Transactional
    public void recompute(UUID creatorId) {
        UgcCreatorProfile profile = profiles.findByCreatorId(creatorId).orElse(null);
        Creator creator = creators.findById(creatorId).orElse(null);
        if (profile == null || creator == null) {
            return;
        }
        List<CampaignCreator> mine = campaignCreators.findAllByCreatorId(creatorId);
        int declines = (int) mine.stream().filter(c -> c.getRespondedAt() != null
                && (c.getStatus() == CreatorCampaignStatus.DECLINED || c.getStatus() == CreatorCampaignStatus.REPLACED)).count();
        int accepted = (int) mine.stream().filter(c -> ACCEPTED.contains(c.getStatus())).count();

        List<CampaignCreator> done = mine.stream().filter(c -> DONE.contains(c.getStatus())).toList();
        Map<UUID, UgcDeliverable> finals = done.isEmpty() ? Map.of() : deliverables.findByCampaignCreatorIdIn(done.stream().map(CampaignCreator::getId).toList())
                .stream().filter(d -> d.getType() == DeliverableType.FINAL)
                .collect(Collectors.toMap(UgcDeliverable::getCampaignCreatorId, Function.identity(), (a, b) -> a));
        int late = 0;
        long totalDays = 0;
        int counted = 0;
        Duration window = settings.getDays(PlatformSettingsService.Keys.UGC_DELIVERY_DAYS);
        for (CampaignCreator c : done) {
            UgcDeliverable fin = finals.get(c.getId());
            if (fin == null || c.getDeliveryDeadline() == null) {
                continue;
            }
            Instant delivered = fin.getUploadedAt();
            if (delivered.isAfter(c.getDeliveryDeadline())) {
                late++;
            }
            Instant start = c.getDeliveryDeadline().minus(window);
            totalDays += Math.max(1, (long) Math.ceil(Duration.between(start, delivered).toHours() / 24.0));
            counted++;
        }
        double reliability = BrandFitFormula.reliability(late, declines) * 100.0;
        double acceptance = accepted + declines == 0 ? 1.0 : accepted / (double) (accepted + declines);
        double engagement = Math.min(1.0, observedEngagement(mine, profile) / 0.10);
        double rating = creator.getRatingCount() > 0 ? creator.getRatingAvg().doubleValue() / 5.0 * 30.0 : 15.0;
        double performance = Math.min(100.0, engagement * 70.0 + rating);

        profile.applyScores(score(performance), score(reliability), BigDecimal.valueOf(acceptance).setScale(4, RoundingMode.HALF_UP),
                counted == 0 ? null : (int) Math.max(1, Math.round(totalDays / (double) counted)));
        jdbc.sql("INSERT INTO creator_score_history (creator_id, reliability_score, performance_score, late_deliveries, declines, computed_at) "
                        + "VALUES (:creator, :reliability, :performance, :late, :declines, :at)")
                .param("creator", creatorId).param("reliability", score(reliability)).param("performance", score(performance))
                .param("late", late).param("declines", declines).param("at", java.sql.Timestamp.from(clock.instant())).update();
    }

    /** Engagement moyen réellement observé (dernier instantané de chaque contenu) ; à défaut, celui déclaré dans le profil. */
    private double observedEngagement(List<CampaignCreator> mine, UgcCreatorProfile profile) {
        if (mine.isEmpty()) {
            return profile.getEngagementRate().doubleValue();
        }
        Map<UUID, Double> latest = new java.util.HashMap<>();
        for (var i : insights.findByCampaignCreatorIdInOrderByFetchedAtDescIdDesc(mine.stream().map(CampaignCreator::getId).toList())) {
            latest.putIfAbsent(i.getCampaignCreatorId(), i.getEngagementRate().doubleValue());
        }
        return latest.isEmpty() ? profile.getEngagementRate().doubleValue()
                : latest.values().stream().mapToDouble(Double::doubleValue).average().orElse(profile.getEngagementRate().doubleValue());
    }

    private static BigDecimal score(double v) {
        return BigDecimal.valueOf(Math.min(100.0, Math.max(0.0, v))).setScale(2, RoundingMode.HALF_UP);
    }
}
