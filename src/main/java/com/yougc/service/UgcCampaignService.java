package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.UgcDtos.CampaignCreatorView;
import com.yougc.dto.UgcDtos.CampaignDashboardView;
import com.yougc.dto.UgcDtos.CampaignHistoryView;
import com.yougc.dto.UgcDtos.CampaignRequest;
import com.yougc.dto.UgcDtos.CampaignSummaryView;
import com.yougc.dto.UgcDtos.CampaignView;
import com.yougc.dto.UgcDtos.PlanRequest;
import com.yougc.dto.UgcDtos.PlanView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Creator;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcDeliverable;
import com.yougc.entity.UgcShipping;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.DeliverableStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.ShippingStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.event.UgcEvents.CampaignActivatedEvent;
import com.yougc.event.UgcEvents.CampaignCancelledEvent;
import com.yougc.event.UgcEvents.CampaignCompletedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.mapper.UgcMapper;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.repository.UgcCampaignRepository;
import com.yougc.repository.UgcCampaignStatusHistoryRepository;
import com.yougc.repository.UgcCreatorProfileRepository;
import com.yougc.repository.UgcDeliverableRepository;
import com.yougc.repository.UgcShippingRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import com.yougc.util.PlanCalculator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Campagnes UGC multi-créateurs (M12) : assistant de création, accès, annulation, activation (quand le dépôt de la
 * marque est en séquestre), progression (REVIEWING, COMPLETED) et tableau de bord.
 */
@Service
public class UgcCampaignService {

    /** Créateurs qui comptent dans l'équipe d'une campagne (hors refus, remplacés et offres retirées). */
    public static final Set<CreatorCampaignStatus> ROSTER = EnumSet.of(CreatorCampaignStatus.ACCEPTED,
            CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);
    private static final Set<CreatorCampaignStatus> COMMITTED = EnumSet.of(CreatorCampaignStatus.PENDING,
            CreatorCampaignStatus.ACCEPTED, CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.PAID);
    private static final Set<String> SORTABLE = Set.of("createdAt", "name", "status", "budgetTotal");
    private static final Set<String> CREATOR_SORTABLE = Set.of("createdAt", "price", "brandFitScore", "status");

    /** Un créateur de campagne avec sa campagne, après contrôle d'accès. */
    public record Participation(CampaignCreator creator, UgcCampaign campaign) {
    }

    private final UgcCampaignRepository campaigns;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcCampaignStatusHistoryRepository history;
    private final UgcCreatorProfileRepository profiles;
    private final UgcDeliverableRepository deliverables;
    private final UgcShippingRepository shippings;
    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final UgcCampaignStateMachine machine;
    private final CampaignCreatorStateMachine creatorMachine;
    private final EscrowService escrow;
    private final PlatformSettingsService settings;
    private final UgcMapper mapper;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public UgcCampaignService(UgcCampaignRepository campaigns, CampaignCreatorRepository campaignCreators,
                              UgcCampaignStatusHistoryRepository history, UgcCreatorProfileRepository profiles,
                              UgcDeliverableRepository deliverables, UgcShippingRepository shippings,
                              PaymentRepository payments, PaymentSplitRepository splits, CreatorRepository creators,
                              BrandProfileService brands, CreatorProfileService creatorProfiles,
                              UgcCampaignStateMachine machine, CampaignCreatorStateMachine creatorMachine,
                              EscrowService escrow, PlatformSettingsService settings, UgcMapper mapper,
                              ApplicationEventPublisher events, Clock clock) {
        this.campaigns = campaigns;
        this.campaignCreators = campaignCreators;
        this.history = history;
        this.profiles = profiles;
        this.deliverables = deliverables;
        this.shippings = shippings;
        this.payments = payments;
        this.splits = splits;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.machine = machine;
        this.creatorMachine = creatorMachine;
        this.escrow = escrow;
        this.settings = settings;
        this.mapper = mapper;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ assistant : estimation, création, modification

    /** Estimation sans enregistrement : complète les grandeurs manquantes à partir du vivier de créateurs. */
    @Transactional(readOnly = true)
    public PlanView estimate(Actor actor, PlanRequest request) {
        requireBrand(actor);
        return plan(request.targetReach(), Currencies.checkedAmount(request.budgetTotal(), Currencies.PLATFORM), request.expectedCreators());
    }

    @Transactional
    public CampaignView create(Actor actor, CampaignRequest request) {
        requireBrand(actor);
        UUID brandId = brands.brandIdOf(actor.userId());
        UgcCampaign campaign = new UgcCampaign(brandId);
        define(campaign, request);
        campaign = campaigns.saveAndFlush(campaign);
        machine.recordCreation(campaign, actor.userId());
        return mapper.toView(campaign);
    }

    /** Les étapes de l'assistant restent modifiables tant que la campagne est en SETUP. */
    @Transactional
    public CampaignView update(Actor actor, UUID campaignId, CampaignRequest request) {
        requireBrand(actor);
        UgcCampaign campaign = lockedBrandCampaign(actor, campaignId);
        if (campaign.getStatus() != CampaignStatus.SETUP) {
            throw new ConflictException("CAMPAIGN_NOT_EDITABLE", "A campaign can only be edited in SETUP (it is " + campaign.getStatus() + ")");
        }
        define(campaign, request);
        campaigns.flush();
        return mapper.toView(campaign);
    }

    private void define(UgcCampaign campaign, CampaignRequest r) {
        if (r.startDate() != null && r.endDate() != null && r.endDate().isBefore(r.startDate())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "endDate must not be before startDate");
        }
        PlanView plan = plan(r.targetReach(), Currencies.checkedAmount(r.budgetTotal(), Currencies.PLATFORM), r.expectedCreators());
        boolean ships = r.shipsProduct() != null ? r.shipsProduct()
                : r.objective() == com.yougc.enums.CampaignObjective.PRODUCT_SEEDING;
        campaign.define(r.name().trim(), r.objective(), r.productType().trim(), r.productDescription(),
                r.targetReach() != null ? r.targetReach() : plan.estimatedReach(), plan.budgetTotal(), plan.expectedCreators(),
                r.startDate(), r.endDate(), r.tone() == null || r.tone().isBlank() ? null : r.tone().trim(),
                r.platforms() == null ? new ArrayList<>() : r.platforms().stream().map(Enum::name).distinct().collect(Collectors.toCollection(ArrayList::new)),
                r.targetCountries() == null ? new ArrayList<>() : r.targetCountries().stream().distinct().collect(Collectors.toCollection(ArrayList::new)),
                r.formats() == null ? new ArrayList<>() : new ArrayList<>(r.formats()), ships);
    }

    private PlanView plan(Long reach, BigDecimal budget, Integer creatorCount) {
        if (reach == null && budget == null && creatorCount == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Provide at least one of: expectedCreators, budgetTotal, targetReach");
        }
        BigDecimal avgPrice = settings.getDecimal(PlatformSettingsService.Keys.UGC_DEFAULT_PRICE);
        long avgViews = settings.getInt(PlatformSettingsService.Keys.UGC_DEFAULT_VIEWS);
        boolean fromPool = false;
        List<Object[]> rows = profiles.poolAverages();
        if (!rows.isEmpty() && rows.get(0)[0] != null && rows.get(0)[1] != null) {
            BigDecimal poolPrice = BigDecimal.valueOf(((Number) rows.get(0)[0]).doubleValue()).setScale(Currencies.platformDecimals(), RoundingMode.HALF_UP);
            long poolViews = Math.round(((Number) rows.get(0)[1]).doubleValue());
            if (poolPrice.signum() > 0 && poolViews > 0) {
                avgPrice = poolPrice;
                avgViews = poolViews;
                fromPool = true;
            }
        }
        PlanCalculator.Plan plan = PlanCalculator.compute(reach, budget, creatorCount, avgPrice, avgViews);
        int min = settings.getInt(PlatformSettingsService.Keys.UGC_MIN_CREATORS);
        int max = settings.getInt(PlatformSettingsService.Keys.UGC_MAX_CREATORS);
        if (plan.expectedCreators() < min || plan.expectedCreators() > max) {
            throw new RuleViolationException("CREATORS_OUT_OF_RANGE",
                    "A campaign needs between " + min + " and " + max + " creators (this plan gives " + plan.expectedCreators() + ")",
                    List.of(new Violation(creatorCount != null ? "expectedCreators" : budget != null ? "budgetTotal" : "targetReach",
                            "CREATORS_OUT_OF_RANGE", "The plan gives " + plan.expectedCreators() + " creators; allowed: " + min + " to " + max)));
        }
        return new PlanView(plan.expectedCreators(), plan.budgetTotal(), plan.estimatedReach(), avgPrice, avgViews, fromPool);
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public CampaignView get(Actor actor, UUID campaignId) {
        return mapper.toView(brandCampaign(actor, campaignId));
    }

    @Transactional(readOnly = true)
    public PageResponse<CampaignSummaryView> list(Actor actor, CampaignStatus status, Pageable pageable) {
        if (actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Creators see their offers, not the brand's campaigns");
        }
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<UgcCampaign> page;
        if (actor.isAdmin()) {
            page = status == null ? campaigns.findAll(safe) : campaigns.findByStatus(status, safe);
        } else {
            UUID brandId = brands.brandIdOf(actor.userId());
            page = status == null ? campaigns.findByBrandId(brandId, safe) : campaigns.findByBrandIdAndStatus(brandId, status, safe);
        }
        return PageResponse.from(page, mapper::toSummary);
    }

    @Transactional(readOnly = true)
    public List<CampaignHistoryView> history(Actor actor, UUID campaignId) {
        brandCampaign(actor, campaignId);
        return history.findByCampaignIdOrderByChangedAtAsc(campaignId).stream().map(mapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<CampaignCreatorView> creators(Actor actor, UUID campaignId, CreatorCampaignStatus status, Pageable pageable) {
        brandCampaign(actor, campaignId);
        Pageable safe = PageRequests.sanitize(pageable, CREATOR_SORTABLE, Sort.by(Sort.Direction.DESC, "brandFitScore"), "id");
        Page<CampaignCreator> page = status == null ? campaignCreators.findByCampaignId(campaignId, safe)
                : campaignCreators.findByCampaignIdAndStatus(campaignId, status, safe);
        List<CampaignCreatorView> views = views(page.getContent());
        return new PageResponse<>(views, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    /** Vues des créateurs de campagne avec leur nom et l'état de l'envoi (deux requêtes pour toute la liste). */
    @Transactional(readOnly = true)
    public List<CampaignCreatorView> views(List<CampaignCreator> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> names = creators.findAllById(list.stream().map(CampaignCreator::getCreatorId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Creator::getId, Creator::getDisplayName));
        Map<UUID, ShippingStatus> shipping = shippings.findByCampaignCreatorIdIn(list.stream().map(CampaignCreator::getId).toList())
                .stream().collect(Collectors.toMap(UgcShipping::getCampaignCreatorId, UgcShipping::getStatus));
        return list.stream().map(c -> new CampaignCreatorView(c.getId(), c.getCampaignId(), c.getCreatorId(),
                names.getOrDefault(c.getCreatorId(), ""), c.getStatus(), c.getPrice(), c.getEstimatedViews(),
                c.getBrandFitScore().doubleValue(), c.getDeliveryDeadline(), c.getOfferQueuedAt(), c.getOfferedAt(),
                c.getOfferExpiresAt(), c.getRespondedAt(), c.getReplacedById(), shipping.get(c.getId()))).toList();
    }

    // ------------------------------------------------------------------ contrôle d'accès

    /** La campagne de la marque connectée (ou n'importe laquelle pour un admin) ; 404 sinon, jamais 403 (pas de fuite). */
    @Transactional(readOnly = true)
    public UgcCampaign brandCampaign(Actor actor, UUID campaignId) {
        UgcCampaign campaign = campaigns.findById(campaignId).orElseThrow(() -> new ResourceNotFoundException("campaign", campaignId));
        requireOwner(actor, campaign);
        return campaign;
    }

    /** Idem, avec verrou pessimiste (les décisions sur une campagne sont sérialisées). */
    @Transactional
    public UgcCampaign lockedBrandCampaign(Actor actor, UUID campaignId) {
        UgcCampaign campaign = campaigns.findByIdForUpdate(campaignId).orElseThrow(() -> new ResourceNotFoundException("campaign", campaignId));
        requireOwner(actor, campaign);
        return campaign;
    }

    private void requireOwner(Actor actor, UgcCampaign campaign) {
        if (actor.isAdmin()) {
            return;
        }
        if (!actor.isBrand() || !brands.brandIdOf(actor.userId()).equals(campaign.getBrandId())) {
            throw new ResourceNotFoundException("campaign", campaign.getId());
        }
    }

    /**
     * Un créateur de campagne vu par son créateur, par la marque de la campagne ou par un admin ; 404 pour tout autre.
     * Les verrous sont pris dans l'ordre campagne → créateur de campagne.
     */
    @Transactional
    public Participation participation(Actor actor, UUID campaignCreatorId, boolean lock) {
        CampaignCreator probe = campaignCreators.findById(campaignCreatorId)
                .orElseThrow(() -> new ResourceNotFoundException("campaign creator", campaignCreatorId));
        UgcCampaign campaign = lock ? campaigns.findByIdForUpdate(probe.getCampaignId()).orElseThrow()
                : campaigns.findById(probe.getCampaignId()).orElseThrow();
        CampaignCreator cc = lock ? campaignCreators.findByIdForUpdate(campaignCreatorId).orElseThrow() : probe;
        boolean allowed = actor.isAdmin()
                || (actor.isBrand() && brands.brandIdOf(actor.userId()).equals(campaign.getBrandId()))
                || (actor.isCreator() && creatorProfiles.creatorIdOf(actor.userId()).equals(cc.getCreatorId()));
        if (!allowed) {
            throw new ResourceNotFoundException("campaign creator", campaignCreatorId);
        }
        return new Participation(cc, campaign);
    }

    private static void requireBrand(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand manages UGC campaigns");
        }
    }

    // ------------------------------------------------------------------ annulation

    /** Annule la campagne : offres retirées, dépôt remboursé (moins les frais de traitement), parts déjà libérées conservées. */
    @Transactional
    public CampaignView cancel(Actor actor, UUID campaignId, String reason) {
        if (actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand or an admin cancels a campaign");
        }
        UgcCampaign campaign = lockedBrandCampaign(actor, campaignId);
        machine.transition(campaign, CampaignStatus.CANCELLED, actor.userId(), reason == null || reason.isBlank() ? "Cancelled" : reason);
        withdrawOffers(campaignId);
        campaigns.flush();
        escrow.onCampaignCancelled(campaignId);
        events.publishEvent(new CampaignCancelledEvent(campaignId, actor.userId(), reason));
        return mapper.toView(campaign);
    }

    /** Les offres sans réponse sont retirées (PENDING → REPLACED, sans remplaçant). */
    @Transactional
    public int withdrawOffers(UUID campaignId) {
        List<CampaignCreator> pending = campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.PENDING));
        pending.forEach(c -> creatorMachine.transition(c, CreatorCampaignStatus.REPLACED));
        campaignCreators.flush();
        return pending.size();
    }

    // ------------------------------------------------------------------ activation et progression

    /** Le dépôt est en séquestre : MATCHING → ACTIVE, échéances de livraison des créateurs sans produit à recevoir. */
    @Transactional
    public void activate(UUID campaignId) {
        UgcCampaign campaign = campaigns.findByIdForUpdate(campaignId).orElseThrow(() -> new ResourceNotFoundException("campaign", campaignId));
        if (campaign.getStatus() != CampaignStatus.MATCHING) {
            return; // rejeu
        }
        Instant now = clock.instant();
        machine.transition(campaign, CampaignStatus.ACTIVE, null, "Funds escrowed");
        campaign.markActivated(now);
        if (!campaign.isShipsProduct()) {
            Instant deadline = now.plus(settings.getDays(PlatformSettingsService.Keys.UGC_DELIVERY_DAYS));
            campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.ACCEPTED))
                    .forEach(c -> c.scheduleDeadline(deadline));
        }
        campaigns.flush();
        events.publishEvent(new CampaignActivatedEvent(campaignId));
    }

    /**
     * Tous les contenus FINAL sont livrés → REVIEWING ; tous les créateurs sont payés → COMPLETED. Appelé après chaque
     * livraison FINAL et chaque libération de fonds.
     */
    @Transactional
    public void refreshProgress(UUID campaignId) {
        UgcCampaign campaign = campaigns.findByIdForUpdate(campaignId).orElseThrow();
        if (campaign.getStatus() != CampaignStatus.ACTIVE && campaign.getStatus() != CampaignStatus.REVIEWING) {
            return;
        }
        List<CampaignCreator> roster = campaignCreators.findByCampaignIdAndStatusIn(campaignId, ROSTER);
        if (roster.isEmpty()) {
            return;
        }
        Set<UUID> withFinal = deliverables.findByCampaignCreatorIdIn(roster.stream().map(CampaignCreator::getId).toList()).stream()
                .filter(d -> d.getType() == DeliverableType.FINAL).map(UgcDeliverable::getCampaignCreatorId).collect(Collectors.toSet());
        boolean allDelivered = roster.stream().allMatch(c -> withFinal.contains(c.getId()) || c.getStatus() != CreatorCampaignStatus.ACCEPTED);
        if (campaign.getStatus() == CampaignStatus.ACTIVE && allDelivered) {
            machine.transition(campaign, CampaignStatus.REVIEWING, null, "Every creator delivered");
        }
        boolean allPaid = roster.stream().allMatch(c -> c.getStatus() == CreatorCampaignStatus.PAID);
        if (campaign.getStatus() == CampaignStatus.REVIEWING && allPaid) {
            machine.transition(campaign, CampaignStatus.COMPLETED, null, "Every creator approved and paid");
            events.publishEvent(new CampaignCompletedEvent(campaignId));
        }
        campaigns.flush();
    }

    // ------------------------------------------------------------------ tableau de bord

    @Transactional(readOnly = true)
    public CampaignDashboardView dashboard(Actor actor, UUID campaignId) {
        UgcCampaign campaign = brandCampaign(actor, campaignId);
        List<CampaignCreator> all = campaignCreators.findByCampaignIdOrderByCreatedAtAsc(campaignId);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (CreatorCampaignStatus s : CreatorCampaignStatus.values()) {
            byStatus.put(s.name(), all.stream().filter(c -> c.getStatus() == s).count());
        }
        List<UUID> ids = all.stream().map(CampaignCreator::getId).toList();
        long toReview = ids.isEmpty() ? 0 : deliverables.findByCampaignCreatorIdIn(ids).stream()
                .filter(d -> d.getStatus() == DeliverableStatus.PENDING && d.getType() != DeliverableType.RAW).count();
        Map<String, Long> shippingByStatus = new LinkedHashMap<>();
        for (ShippingStatus s : ShippingStatus.values()) {
            shippingByStatus.put(s.name(), 0L);
        }
        if (!ids.isEmpty()) {
            shippings.findByCampaignCreatorIdIn(ids).forEach(sh -> shippingByStatus.merge(sh.getStatus().name(), 1L, Long::sum));
        }
        BigDecimal escrowed = BigDecimal.ZERO;
        BigDecimal released = BigDecimal.ZERO;
        Payment payment = payments.findActiveByUgcCampaignId(campaignId).orElse(null);
        if (payment != null) {
            for (PaymentSplit s : splits.findByPaymentIdOrderByCreatedAtAsc(payment.getId())) {
                if (s.getStatus() == SplitStatus.PENDING) {
                    escrowed = escrowed.add(s.getAmount());
                } else if (s.getStatus() == SplitStatus.RELEASED) {
                    released = released.add(s.getAmount());
                }
            }
        }
        List<CampaignCreator> committed = all.stream().filter(c -> COMMITTED.contains(c.getStatus())).toList();
        BigDecimal committedAmount = committed.stream().map(CampaignCreator::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        long estimatedReach = committed.stream().mapToLong(CampaignCreator::getEstimatedViews).sum();
        long roster = all.stream().filter(c -> ROSTER.contains(c.getStatus())).count();
        long paid = byStatus.get(CreatorCampaignStatus.PAID.name());
        int progress = campaign.getStatus() == CampaignStatus.COMPLETED ? 100
                : roster == 0 || campaign.getStatus().ordinal() < CampaignStatus.ACTIVE.ordinal() ? 0 : (int) (paid * 100 / roster);
        return new CampaignDashboardView(campaignId, campaign.getStatus(), campaign.getExpectedCreators(), campaign.getBudgetTotal(),
                committedAmount, escrowed, released, campaign.getTargetReach(), estimatedReach, byStatus,
                all.stream().filter(c -> c.getOfferedAt() == null && c.getOfferQueuedAt() != null && c.getStatus() == CreatorCampaignStatus.PENDING).count(),
                all.stream().filter(c -> c.getOfferedAt() != null).count(), toReview, shippingByStatus, progress);
    }

    // ------------------------------------------------------------------ requêtes pour les listeners

    @Transactional(readOnly = true)
    public UUID userIdOfCreator(UUID creatorId) {
        return creatorProfiles.userIdOfCreator(creatorId);
    }

    @Transactional(readOnly = true)
    public UUID brandUserIdOf(UUID campaignId) {
        return brands.userIdOfBrand(campaigns.findById(campaignId).orElseThrow(() -> new ResourceNotFoundException("campaign", campaignId)).getBrandId());
    }

    @Transactional(readOnly = true)
    public List<UUID> creatorUserIds(UUID campaignId, Set<CreatorCampaignStatus> statuses) {
        return campaignCreators.findByCampaignIdAndStatusIn(campaignId, statuses).stream()
                .map(c -> creatorProfiles.userIdOfCreator(c.getCreatorId())).distinct().toList();
    }

    /** Plusieurs campagnes en une requête (listes), sans contrôle d'accès : l'appelant a déjà vérifié le droit de les voir. */
    @Transactional(readOnly = true)
    public Map<UUID, UgcCampaign> campaignsById(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? Map.of() : campaigns.findAllById(ids).stream().collect(Collectors.toMap(UgcCampaign::getId, c -> c));
    }

    /** Une campagne sans contrôle d'accès (l'appelant a déjà vérifié le droit de la voir). */
    @Transactional(readOnly = true)
    public UgcCampaign campaignById(UUID campaignId) {
        return campaigns.findById(campaignId).orElseThrow(() -> new ResourceNotFoundException("campaign", campaignId));
    }
}
