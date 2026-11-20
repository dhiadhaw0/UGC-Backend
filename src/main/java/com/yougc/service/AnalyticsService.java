package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.UgcDtos.CampaignInsightsView;
import com.yougc.dto.UgcDtos.CreatorInsightRow;
import com.yougc.dto.UgcDtos.InsightRequest;
import com.yougc.dto.UgcDtos.InsightView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcInsight;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.InsightSource;
import com.yougc.event.UgcEvents.InsightRecordedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.UgcInsightRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Performances des campagnes (M13) : saisie manuelle des chiffres d'un contenu publié (le créateur ou la marque ;
 * un collecteur par API des réseaux viendra avec {@link InsightSource#API}), engagement, CPM, valeur média et ROI
 * estimés, classement des créateurs.
 */
@Service
public class AnalyticsService {

    /** Les contenus ne sont publiés qu'une fois le FINAL approuvé. */
    private static final Set<CreatorCampaignStatus> PUBLISHABLE = EnumSet.of(CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);

    private final UgcInsightRepository insights;
    private final CampaignCreatorRepository campaignCreators;
    private final CreatorRepository creators;
    private final UgcCampaignService campaigns;
    private final PlatformSettingsService settings;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AnalyticsService(UgcInsightRepository insights, CampaignCreatorRepository campaignCreators, CreatorRepository creators,
                            UgcCampaignService campaigns, PlatformSettingsService settings, ApplicationEventPublisher events, Clock clock) {
        this.insights = insights;
        this.campaignCreators = campaignCreators;
        this.creators = creators;
        this.campaigns = campaigns;
        this.settings = settings;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ saisie

    @Transactional
    public InsightView record(Actor actor, UUID campaignCreatorId, InsightRequest request) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the creator or the brand of the campaign enters insights");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, false);
        if (!PUBLISHABLE.contains(p.creator().getStatus())) {
            throw new ConflictException("CONTENT_NOT_PUBLISHED", "Insights are entered once the FINAL content is approved (status "
                    + p.creator().getStatus() + ")");
        }
        long views = request.views();
        long likes = orZero(request.likes());
        long comments = orZero(request.comments());
        long shares = orZero(request.shares());
        long saves = orZero(request.saves());
        long interactions = likes + comments + shares + saves;
        if (interactions > views) {
            throw new RuleViolationException("INCONSISTENT_METRICS", "Interactions (" + interactions + ") cannot exceed views (" + views + ")",
                    List.of(new Violation("views", "INCONSISTENT_METRICS", "likes + comments + shares + saves must not exceed views")));
        }
        UgcInsight saved = insights.saveAndFlush(new UgcInsight(campaignCreatorId, request.postUrl().trim(), views, likes, comments,
                shares, saves, engagement(interactions, views), InsightSource.MANUAL, clock.instant()));
        events.publishEvent(new InsightRecordedEvent(p.campaign().getId(), campaignCreatorId, p.creator().getCreatorId()));
        return view(saved);
    }

    /**
     * Relevé automatique (job de synchronisation) : même contrôle de cohérence que la saisie, source API. Le créateur et la
     * marque n'interviennent pas ; l'événement déclenche le recalcul des scores comme pour une saisie manuelle.
     *
     * @return false si les chiffres reçus sont incohérents (interactions > vues) : rien n'est enregistré
     */
    @Transactional
    public boolean recordFromApi(UUID campaignId, UUID campaignCreatorId, UUID creatorId, String postUrl, InsightCollector.Metrics m) {
        long interactions = m.likes() + m.comments() + m.shares() + m.saves();
        if (m.views() < 0 || interactions > m.views()) {
            return false;
        }
        insights.saveAndFlush(new UgcInsight(campaignCreatorId, postUrl, m.views(), m.likes(), m.comments(), m.shares(), m.saves(),
                engagement(interactions, m.views()), InsightSource.API, clock.instant()));
        events.publishEvent(new InsightRecordedEvent(campaignId, campaignCreatorId, creatorId));
        return true;
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public CampaignInsightsView campaignInsights(Actor actor, UUID campaignId) {
        UgcCampaign campaign = campaigns.brandCampaign(actor, campaignId);
        List<CampaignCreator> roster = campaignCreators.findByCampaignIdAndStatusIn(campaignId, UgcCampaignService.ROSTER);
        Map<UUID, UgcInsight> latest = latestByCampaignCreator(roster);
        Map<UUID, String> names = roster.isEmpty() ? Map.of() : creators.findAllById(roster.stream().map(CampaignCreator::getCreatorId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Creator::getId, Creator::getDisplayName));

        List<CreatorInsightRow> reporting = new ArrayList<>();
        List<CreatorInsightRow> silent = new ArrayList<>();
        long views = 0, likes = 0, comments = 0, shares = 0, saves = 0;
        BigDecimal spend = BigDecimal.ZERO;
        List<CampaignCreator> ordered = new ArrayList<>(roster);
        ordered.sort(Comparator.comparing(CampaignCreator::getId));
        for (CampaignCreator cc : ordered) {
            UgcInsight i = latest.get(cc.getId());
            String name = names.getOrDefault(cc.getCreatorId(), "");
            if (i == null) {
                silent.add(new CreatorInsightRow(null, cc.getId(), cc.getCreatorId(), name, cc.getStatus(), cc.getPrice(), null, null, null,
                        null, null, null, null, cc.getEstimatedViews(), null, null, null));
                continue;
            }
            views += i.getViews();
            likes += i.getLikes();
            comments += i.getComments();
            shares += i.getShares();
            saves += i.getSaves();
            spend = spend.add(cc.getPrice());
            reporting.add(new CreatorInsightRow(null, cc.getId(), cc.getCreatorId(), name, cc.getStatus(), cc.getPrice(), i.getViews(),
                    i.getLikes(), i.getComments(), i.getShares(), i.getSaves(), i.getEngagementRate(), cpm(cc.getPrice(), i.getViews()),
                    cc.getEstimatedViews(), i.getPostUrl(), i.getSource(), i.getFetchedAt()));
        }
        // classement : meilleur engagement d'abord, puis plus de vues
        reporting.sort(Comparator.comparing(CreatorInsightRow::engagementRate).reversed()
                .thenComparing(Comparator.comparing(CreatorInsightRow::views).reversed())
                .thenComparing(CreatorInsightRow::campaignCreatorId));
        List<CreatorInsightRow> ranking = new ArrayList<>();
        for (int k = 0; k < reporting.size(); k++) {
            CreatorInsightRow r = reporting.get(k);
            ranking.add(new CreatorInsightRow(k + 1, r.campaignCreatorId(), r.creatorId(), r.displayName(), r.status(), r.price(), r.views(),
                    r.likes(), r.comments(), r.shares(), r.saves(), r.engagementRate(), r.cpm(), r.estimatedViews(), r.postUrl(), r.source(),
                    r.fetchedAt()));
        }
        ranking.addAll(silent);

        BigDecimal benchmark = settings.getDecimal(PlatformSettingsService.Keys.UGC_BENCHMARK_CPM).setScale(2, RoundingMode.HALF_UP);
        BigDecimal mediaValue = BigDecimal.valueOf(views).multiply(benchmark).divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        BigDecimal roi = spend.signum() == 0 ? null : mediaValue.subtract(spend).divide(spend, 4, RoundingMode.HALF_UP);
        BigDecimal reach = campaign.getTargetReach() == 0 ? null
                : BigDecimal.valueOf(views).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(campaign.getTargetReach()), 2, RoundingMode.HALF_UP);
        return new CampaignInsightsView(campaignId, campaign.getName(), roster.size(), reporting.size(), views, likes, comments, shares,
                saves, engagement(likes + comments + shares + saves, views), spend.setScale(2, RoundingMode.HALF_UP), cpm(spend, views),
                benchmark, mediaValue, roi, campaign.getTargetReach(), reach, ranking);
    }

    /** Historique des instantanés d'un contenu (le plus ancien d'abord). */
    @Transactional(readOnly = true)
    public List<InsightView> history(Actor actor, UUID campaignCreatorId) {
        campaigns.participation(actor, campaignCreatorId, false);
        return insights.findByCampaignCreatorIdOrderByFetchedAtAscIdAsc(campaignCreatorId).stream().map(AnalyticsService::view).toList();
    }

    /** Dernier instantané de chaque créateur de campagne (une requête pour toute la campagne). */
    @Transactional(readOnly = true)
    public Map<UUID, UgcInsight> latestByCampaignCreator(List<CampaignCreator> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        Map<UUID, UgcInsight> latest = new HashMap<>();
        for (UgcInsight i : insights.findByCampaignCreatorIdInOrderByFetchedAtDescIdDesc(list.stream().map(CampaignCreator::getId).toList())) {
            latest.putIfAbsent(i.getCampaignCreatorId(), i); // trié du plus récent au plus ancien
        }
        return latest;
    }

    // ------------------------------------------------------------------ calculs

    /** Interactions ÷ vues (0 sans vue), 4 décimales. */
    static BigDecimal engagement(long interactions, long views) {
        return views == 0 ? BigDecimal.ZERO.setScale(4) : BigDecimal.valueOf(interactions).divide(BigDecimal.valueOf(views), 4, RoundingMode.HALF_UP);
    }

    /** Coût pour mille vues ; null sans vue. */
    static BigDecimal cpm(BigDecimal cost, long views) {
        return views == 0 ? null : cost.multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(views), 2, RoundingMode.HALF_UP);
    }

    private static long orZero(Long v) {
        return v == null ? 0 : v;
    }

    private static InsightView view(UgcInsight i) {
        return new InsightView(i.getId(), i.getCampaignCreatorId(), i.getPostUrl(), i.getViews(), i.getLikes(), i.getComments(),
                i.getShares(), i.getSaves(), i.getEngagementRate(), i.getSource(), i.getFetchedAt());
    }
}
