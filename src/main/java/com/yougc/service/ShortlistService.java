package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.UgcDtos.CampaignCreatorView;
import com.yougc.dto.UgcDtos.ConfirmShortlistRequest;
import com.yougc.dto.UgcDtos.ShortlistEntry;
import com.yougc.dto.UgcDtos.ShortlistView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.repository.AvailabilityRepository;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.UgcCreatorProfileRepository;
import com.yougc.util.UgcBrandFit;
import com.yougc.util.ViewsPredictor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shortlist d'une campagne (auto ou manuelle) : les créateurs vérifiés, disponibles, payables, qui acceptent les
 * missions payées, classés par Brand Fit ({@link UgcScoringService}). La confirmation crée les créateurs de campagne
 * (PENDING, sans offre) et fait passer la campagne en MATCHING.
 */
@Service
public class ShortlistService {

    /** Un créateur éligible avec son score. */
    public record Candidate(Creator creator, UgcCreatorProfile profile, double score, long estimatedViews) {
        public BigDecimal price() {
            return profile.getPricePerVideo();
        }
    }

    /** Le classement et la façon dont il a été calculé (service IA ou formule de repli). */
    public record Ranking(List<Candidate> candidates, String scoredBy, String modelVersion) {
    }

    private static final int MAX_LIMIT = 200;
    private static final Set<CreatorCampaignStatus> OPEN = EnumSet.of(CreatorCampaignStatus.PENDING, CreatorCampaignStatus.ACCEPTED,
            CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);

    private final UgcCreatorProfileRepository profiles;
    private final CreatorRepository creators;
    private final CampaignCreatorRepository campaignCreators;
    private final AvailabilityRepository availability;
    private final CreatorTaxonomyService taxonomy;
    private final PayoutAccountService payouts;
    private final UgcScoringService scoring;
    private final AiShortlistOptimizer optimizer;
    private final UgcCampaignService campaigns;
    private final UgcCampaignStateMachine machine;
    private final PlatformSettingsService settings;

    public ShortlistService(UgcCreatorProfileRepository profiles, CreatorRepository creators,
                            CampaignCreatorRepository campaignCreators, AvailabilityRepository availability,
                            CreatorTaxonomyService taxonomy, PayoutAccountService payouts, UgcScoringService scoring,
                            AiShortlistOptimizer optimizer,
                            UgcCampaignService campaigns, UgcCampaignStateMachine machine, PlatformSettingsService settings) {
        this.profiles = profiles;
        this.creators = creators;
        this.campaignCreators = campaignCreators;
        this.availability = availability;
        this.taxonomy = taxonomy;
        this.payouts = payouts;
        this.scoring = scoring;
        this.optimizer = optimizer;
        this.campaigns = campaigns;
        this.machine = machine;
        this.settings = settings;
    }

    // ------------------------------------------------------------------ classement

    /**
     * Les créateurs éligibles à la campagne, du meilleur Brand Fit au moins bon (à score égal, le moins cher d'abord).
     * @param excluded créateurs déjà engagés dans la campagne (tous statuts) : jamais reproposés
     */
    @Transactional(readOnly = true)
    public List<Candidate> rank(UgcCampaign campaign, Set<UUID> excluded) {
        return rankWithSource(campaign, excluded).candidates();
    }

    @Transactional(readOnly = true)
    public Ranking rankWithSource(UgcCampaign campaign, Set<UUID> excluded) {
        List<UgcCreatorProfile> eligible = profiles.findEligible().stream()
                .filter(p -> !excluded.contains(p.getCreatorId()))
                .filter(p -> campaign.getPlatforms().isEmpty() || campaign.getPlatforms().contains(p.getPlatform().name()))
                .toList();
        if (eligible.isEmpty()) {
            return new Ranking(List.of(), UgcScoringService.SOURCE_RULES, UgcBrandFit.FORMULA_VERSION);
        }
        List<UUID> ids = eligible.stream().map(UgcCreatorProfile::getCreatorId).toList();
        Set<UUID> payable = payouts.payableOf(ids);
        Set<UUID> blocked = campaign.getStartDate() != null && campaign.getEndDate() != null
                ? new HashSet<>(availability.findBlockedCreatorIds(ids, campaign.getStartDate(), campaign.getEndDate())) : Set.of();
        Map<UUID, Creator> byId = creators.findAllById(ids).stream().collect(Collectors.toMap(Creator::getId, Function.identity()));
        Map<UUID, Set<String>> categories = taxonomy.categoryNamesOf(ids);
        Map<UUID, Set<String>> tones = taxonomy.toneTagsOf(ids);

        List<UgcScoringService.ScoringInput> inputs = new ArrayList<>();
        for (UgcCreatorProfile p : eligible) {
            Creator c = byId.get(p.getCreatorId());
            if (c == null || !payable.contains(p.getCreatorId()) || blocked.contains(p.getCreatorId())) {
                continue;
            }
            inputs.add(new UgcScoringService.ScoringInput(c, p, categories.getOrDefault(c.getId(), Set.of()),
                    tones.getOrDefault(c.getId(), Set.of())));
        }
        UgcScoringService.Outcome outcome = scoring.scoreAll(campaign, inputs);
        Map<UUID, Long> aiViews = scoring.predictViews(campaign, inputs); // vide si l'IA est inactive ou en panne
        List<Candidate> ranked = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            UgcScoringService.ScoringInput in = inputs.get(i);
            long views = aiViews.getOrDefault(in.creator().getId(), ViewsPredictor.predict(campaign.getProductType(), in.categories(),
                    in.profile().getReliabilityScore().doubleValue(), in.profile().getAvgViews()).views());
            ranked.add(new Candidate(in.creator(), in.profile(), outcome.results().get(i).score(), views));
        }
        ranked.sort(Comparator.comparingDouble(Candidate::score).reversed().thenComparing(Candidate::price)
                .thenComparing(cand -> cand.creator().getId()));
        return new Ranking(ranked, outcome.source(), outcome.modelVersion());
    }

    // ------------------------------------------------------------------ GET /shortlist

    @Transactional(readOnly = true)
    public ShortlistView shortlist(Actor actor, UUID campaignId, Integer limit) {
        UgcCampaign campaign = campaigns.brandCampaign(actor, campaignId);
        requireMatchable(campaign);
        int buffer = settings.getInt(PlatformSettingsService.Keys.UGC_SHORTLIST_BUFFER_PERCENT);
        int size = limit != null ? Math.min(Math.max(limit, 1), MAX_LIMIT)
                : (int) Math.min(MAX_LIMIT, Math.ceil(campaign.getExpectedCreators() * (1 + buffer / 100.0)));
        Ranking ranking = rankWithSource(campaign, engagedCreatorIds(campaignId));
        List<ShortlistEntry> entries = ranking.candidates().stream().limit(size).map(ShortlistService::entry).toList();
        BigDecimal top = entries.stream().limit(campaign.getExpectedCreators()).map(ShortlistEntry::pricePerVideo)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ShortlistView(campaignId, campaign.getExpectedCreators(), entries, top, ranking.scoredBy(), ranking.modelVersion());
    }

    private static ShortlistEntry entry(Candidate c) {
        UgcCreatorProfile p = c.profile();
        return new ShortlistEntry(c.creator().getId(), c.creator().getDisplayName(), p.getHandle(), p.getPlatform(), p.getTier(),
                p.getAvgViews(), p.getEngagementRate(), p.getPricePerVideo(), round4(c.score()), c.estimatedViews());
    }

    // ------------------------------------------------------------------ POST /shortlist/confirm

    @Transactional
    public List<CampaignCreatorView> confirm(Actor actor, UUID campaignId, ConfirmShortlistRequest request) {
        UgcCampaign campaign = campaigns.lockedBrandCampaign(actor, campaignId);
        requireMatchable(campaign);
        List<CampaignCreator> existing = campaignCreators.findByCampaignIdOrderByCreatedAtAsc(campaignId);
        Set<UUID> engaged = existing.stream().map(CampaignCreator::getCreatorId).collect(Collectors.toSet());
        int active = (int) existing.stream().filter(c -> OPEN.contains(c.getStatus())).count();
        int min = settings.getInt(PlatformSettingsService.Keys.UGC_MIN_CREATORS);
        int max = settings.getInt(PlatformSettingsService.Keys.UGC_MAX_CREATORS);

        List<Candidate> pool = rank(campaign, engaged);
        List<Candidate> selected;
        if (request == null || request.creatorIds() == null || request.creatorIds().isEmpty()) {
            int missing = campaign.getExpectedCreators() - active;
            if (missing <= 0) {
                throw new ConflictException("SHORTLIST_ALREADY_COMPLETE", "The campaign already has its " + campaign.getExpectedCreators() + " creators");
            }
            selected = optimized(campaign, existing, pool, missing);
        } else {
            Map<UUID, Candidate> byCreator = pool.stream().collect(Collectors.toMap(c -> c.creator().getId(), Function.identity()));
            List<Violation> problems = new ArrayList<>();
            selected = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (UUID id : request.creatorIds()) {
                Candidate c = byCreator.get(id);
                if (!seen.add(id)) {
                    problems.add(new Violation("creatorIds", "DUPLICATE_CREATOR", "Creator " + id + " is listed twice"));
                } else if (c == null) {
                    problems.add(new Violation("creatorIds", "CREATOR_NOT_ELIGIBLE", "Creator " + id
                            + " is not eligible (unknown, not verified, unavailable, no payout account, or already in the campaign)"));
                } else {
                    selected.add(c);
                }
            }
            if (!problems.isEmpty()) {
                throw new RuleViolationException("SHORTLIST_INVALID", "Some creators cannot be added to this campaign", problems);
            }
        }
        if (selected.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_ELIGIBLE_CREATOR", "No eligible creator was found for this campaign");
        }
        int total = active + selected.size();
        if (total > max || (campaign.getStatus() == CampaignStatus.SETUP && total < min)) {
            throw new RuleViolationException("CREATORS_OUT_OF_RANGE", "A campaign needs between " + min + " and " + max
                    + " creators (this shortlist gives " + total + ")",
                    List.of(new Violation("creatorIds", "CREATORS_OUT_OF_RANGE", "Allowed: " + min + " to " + max + ", got " + total)));
        }
        BigDecimal committed = campaignCreators.committedAmount(campaignId);
        BigDecimal added = selected.stream().map(Candidate::price).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (committed.add(added).compareTo(campaign.getBudgetTotal()) > 0) {
            throw new RuleViolationException("BUDGET_EXCEEDED", "The creators' prices (" + committed.add(added) + ") exceed the campaign budget ("
                    + campaign.getBudgetTotal() + ")", List.of(new Violation("budgetTotal", "BUDGET_EXCEEDED",
                    "Total " + committed.add(added) + " > budget " + campaign.getBudgetTotal())));
        }
        List<CampaignCreator> created = campaignCreators.saveAll(selected.stream()
                .map(c -> new CampaignCreator(campaignId, c.creator().getId(), c.price(), c.estimatedViews(),
                        BigDecimal.valueOf(c.score()).setScale(4, RoundingMode.HALF_UP))).toList());
        campaignCreators.flush();
        if (campaign.getStatus() == CampaignStatus.SETUP) {
            machine.transition(campaign, CampaignStatus.MATCHING, actor.userId(), "Shortlist confirmed");
        }
        return campaigns.views(created);
    }

    /**
     * Équipe automatique : l'optimiseur IA (budget, nombre, reach) quand il est actif et répond de façon valide, sinon les
     * {@code missing} meilleurs scores. Les contrôles de plage et de budget de {@link #confirm} s'appliquent dans les deux cas.
     */
    private List<Candidate> optimized(UgcCampaign campaign, List<CampaignCreator> existing, List<Candidate> pool, int missing) {
        BigDecimal remainingBudget = campaign.getBudgetTotal().subtract(campaignCreators.committedAmount(campaign.getId()));
        long committedReach = existing.stream().filter(c -> OPEN.contains(c.getStatus())).mapToLong(CampaignCreator::getEstimatedViews).sum();
        List<AiShortlistOptimizer.Option> options = pool.stream().map(c -> new AiShortlistOptimizer.Option(c.creator().getId(), c.score(),
                c.price(), c.profile().getTier().name(), c.estimatedViews())).toList();
        Map<UUID, Candidate> byCreator = pool.stream().collect(Collectors.toMap(c -> c.creator().getId(), Function.identity()));
        return optimizer.select(campaign, options, missing, remainingBudget, campaign.getTargetReach() - committedReach)
                .map(ids -> ids.stream().map(byCreator::get).filter(java.util.Objects::nonNull).toList())
                .filter(list -> !list.isEmpty())
                .orElseGet(() -> pool.stream().limit(missing).toList());
    }

    private void requireMatchable(UgcCampaign campaign) {
        if (campaign.getStatus() != CampaignStatus.SETUP && campaign.getStatus() != CampaignStatus.MATCHING) {
            throw new ConflictException("CAMPAIGN_NOT_MATCHING", "The shortlist is only available in SETUP or MATCHING (campaign is "
                    + campaign.getStatus() + ")");
        }
    }

    /** Tous les créateurs déjà liés à la campagne, quel que soit leur statut (un refus n'est jamais reproposé). */
    private Set<UUID> engagedCreatorIds(UUID campaignId) {
        return campaignCreators.findByCampaignIdOrderByCreatedAtAsc(campaignId).stream()
                .map(CampaignCreator::getCreatorId).collect(Collectors.toSet());
    }

    private static double round4(double v) {
        return Math.round(v * 10_000d) / 10_000d;
    }
}
