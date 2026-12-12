package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.BookingDtos.BookingMemberView;
import com.yougc.dto.BookingDtos.BookingSummaryView;
import com.yougc.dto.BookingDtos.BookingView;
import com.yougc.dto.BookingDtos.CreateBookingRequest;
import com.yougc.dto.BookingDtos.StatusHistoryView;
import com.yougc.dto.PageResponse;
import com.yougc.dto.PaymentDtos.BookingPaymentInfo;
import com.yougc.dto.PaymentDtos.MemberShare;
import com.yougc.entity.Booking;
import com.yougc.entity.BookingMember;
import com.yougc.entity.Brief;
import com.yougc.entity.CampaignProposal;
import com.yougc.entity.CampaignSizeSpec;
import com.yougc.entity.Creator;
import com.yougc.entity.SizeRole;
import com.yougc.entity.SuggestedTeam;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.enums.ProposalStatus;
import com.yougc.event.BookingEvents.BookingCancelledEvent;
import com.yougc.event.BookingEvents.BookingConfirmedEvent;
import com.yougc.event.BookingEvents.BookingCreatedEvent;
import com.yougc.event.BookingEvents.CreatorDeclinedEvent;
import com.yougc.event.BookingEvents.MembersAcceptedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.BookingRepository;
import com.yougc.repository.BookingStatusHistoryRepository;
import com.yougc.repository.BriefRepository;
import com.yougc.repository.CampaignProposalRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.SuggestedTeamMemberRepository;
import com.yougc.repository.SuggestedTeamRepository;
import com.yougc.service.MatchingService.EligibleCreator;
import com.yougc.service.TeamBuilderService.Pick;
import com.yougc.util.PageRequests;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Réservations (M08) : création depuis une proposition choisie, invitations, acceptation / refus / expiration avec
 * remplacement automatique, annulation, confirmation. Les changements de statut passent par les machines à états ;
 * le booking est verrouillé (pessimiste) pendant ces opérations pour sérialiser les réponses simultanées.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final Set<String> SORTABLE = Set.of("createdAt", "status", "shootDate", "totalCost");

    private final BookingRepository bookings;
    private final BookingMemberRepository members;
    private final BookingStatusHistoryRepository history;
    private final BriefRepository briefs;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final CreatorRepository creators;
    private final SuggestedTeamRepository teams;
    private final SuggestedTeamMemberRepository teamMembers;
    private final CampaignProposalRepository campaignProposals;
    private final CatalogService catalog;
    private final MatchingService matching;
    private final BookingStateMachine bookingMachine;
    private final BookingMemberStateMachine memberMachine;
    private final BriefStateMachine briefMachine;
    private final PlatformSettingsService settings;
    private final IdempotencyService idempotency;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final PayoutAccountService payouts;
    private final Clock clock;
    private final AgencyShareService agencyShares;
    private final CommissionService commission;

    public BookingService(BookingRepository bookings, BookingMemberRepository members,
                          BookingStatusHistoryRepository history, BriefRepository briefs, BrandProfileService brands,
                          CreatorProfileService creatorProfiles, CreatorRepository creators,
                          SuggestedTeamRepository teams, SuggestedTeamMemberRepository teamMembers,
                          CampaignProposalRepository campaignProposals, CatalogService catalog,
                          MatchingService matching, BookingStateMachine bookingMachine,
                          BookingMemberStateMachine memberMachine, BriefStateMachine briefMachine,
                          PlatformSettingsService settings, IdempotencyService idempotency,
                          ApplicationEventPublisher events, TransactionTemplate tx, PayoutAccountService payouts,
                          Clock clock, AgencyShareService agencyShares, CommissionService commission) {
        this.bookings = bookings;
        this.members = members;
        this.history = history;
        this.briefs = briefs;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.creators = creators;
        this.teams = teams;
        this.teamMembers = teamMembers;
        this.campaignProposals = campaignProposals;
        this.catalog = catalog;
        this.matching = matching;
        this.bookingMachine = bookingMachine;
        this.memberMachine = memberMachine;
        this.briefMachine = briefMachine;
        this.settings = settings;
        this.idempotency = idempotency;
        this.events = events;
        this.tx = tx;
        this.payouts = payouts;
        this.clock = clock;
        this.agencyShares = agencyShares;
        this.commission = commission;
    }

    private record Seed(UUID creatorId, CreativeRole role, BigDecimal rate) {
    }

    // ------------------------------------------------------------------ création

    /** POST /bookings : idempotent (clé obligatoire) ; une proposition ne donne jamais deux bookings. */
    @Transactional
    public BookingView createBooking(Actor actor, CreateBookingRequest request, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand can create a booking");
        }
        if ((request.teamId() == null) == (request.campaignProposalId() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Provide exactly one of teamId or campaignProposalId");
        }
        String hash = IdempotencyService.hashOf(request.briefId(), request.teamId(), request.campaignProposalId());
        return idempotency.execute(actor.userId(), "booking.create", idempotencyKey, hash, BookingView.class, () -> {
            Brief brief = briefs.findByIdAndBrandId(request.briefId(), brands.brandIdOf(actor.userId()))
                    .orElseThrow(() -> new ResourceNotFoundException("brief", request.briefId()));
            Booking booking = create(brief, request.teamId(), request.campaignProposalId(), actor.userId());
            return view(booking, actor);
        });
    }

    /** Chaîne d'événements : ProposalSelected (équipe) → booking créé et invitations envoyées. */
    @Transactional
    public void createForSelectedTeam(UUID briefId, UUID teamId) {
        Brief brief = briefs.findById(briefId).orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
        create(brief, teamId, null, null);
    }

    private Booking create(Brief brief, UUID teamId, UUID campaignProposalId, UUID actorUserId) {
        Optional<Booking> existing = teamId != null ? bookings.findBySuggestedTeamId(teamId)
                : bookings.findByCampaignProposalId(campaignProposalId);
        if (existing.isPresent()) {
            return existing.get();
        }
        List<Seed> seeds = teamId != null ? seedsFromTeam(brief, teamId) : seedsFromCampaign(brief, campaignProposalId);
        Set<UUID> payable = payouts.payableOf(seeds.stream().map(Seed::creatorId).toList());
        if (seeds.stream().anyMatch(s -> !payable.contains(s.creatorId()))) {
            throw new BusinessRuleException("CREATOR_NOT_PAYABLE",
                    "A creator of this team has not finished the payout onboarding and cannot be invited");
        }

        BigDecimal total = seeds.stream().map(Seed::rate).reduce(BigDecimal.ZERO, BigDecimal::add);
        Booking booking = bookings.saveAndFlush(new Booking(brief.getId(), brief.getBrandId(), teamId, campaignProposalId,
                brief.getBookingMode(), total, feeOf(total, brief.getCurrency(), brief.getBrandId()), brief.getTimelineStart(), brief.getLocation()));
        bookingMachine.recordCreation(booking, actorUserId, "Booking created");
        Instant expiry = clock.instant().plus(settings.getHours(PlatformSettingsService.Keys.INVITE_EXPIRY_HOURS));
        for (BookingMember member : members.saveAll(seeds.stream()
                .map(s -> new BookingMember(booking.getId(), s.creatorId(), s.role(), s.rate(), expiry)).toList())) {
            members.flush();
            agencyShares.freezeFor(member); // si c'est le propriétaire d'une agence : parts figées dès la réservation
        }
        if (brief.getStatus() == BriefStatus.MATCHED) {
            briefMachine.transition(brief, BriefStatus.BOOKED);
        }
        events.publishEvent(new BookingCreatedEvent(booking.getId(), booking.getBrandId()));
        return booking;
    }

    private List<Seed> seedsFromTeam(Brief brief, UUID teamId) {
        SuggestedTeam team = teams.findByIdAndBriefId(teamId, brief.getId())
                .orElseThrow(() -> new ResourceNotFoundException("suggested team", teamId));
        if (team.getStatus() != ProposalStatus.ACCEPTED) {
            throw new ConflictException("PROPOSAL_NOT_SELECTED", "Select this team before booking it");
        }
        return teamMembers.findBySuggestedTeamId(teamId).stream()
                .sorted(Comparator.comparing(m -> m.getRole()))
                .map(m -> new Seed(m.getCreatorId(), m.getRole(), m.getRate())).toList();
    }

    /** Une proposition de campagne n'a pas de créateurs nommés : l'équipe est composée à la réservation. */
    private List<Seed> seedsFromCampaign(Brief brief, UUID proposalId) {
        CampaignProposal proposal = campaignProposals.findByIdAndBriefId(proposalId, brief.getId())
                .orElseThrow(() -> new ResourceNotFoundException("campaign proposal", proposalId));
        if (proposal.getStatus() != ProposalStatus.ACCEPTED) {
            throw new ConflictException("PROPOSAL_NOT_SELECTED", "Select this proposal before booking it");
        }
        CampaignSizeSpec spec = catalog.listCampaignSpecs().stream()
                .filter(s -> s.getId().equals(proposal.getCampaignSizeId())).findFirst().orElseThrow();
        List<CreativeRole> slots = spec.getRoles().stream().sorted(Comparator.comparing(SizeRole::role))
                .flatMap(r -> IntStream.range(0, r.quantity()).mapToObj(i -> r.role())).toList();
        List<Pick> picks = matching.composeTeam(brief, slots, proposal.getBudgetTier(), proposal.getTotalCost())
                .orElseThrow(() -> new BusinessRuleException("CAMPAIGN_TEAM_UNAVAILABLE",
                        "No complete team of available creators fits this proposal's budget"));
        return picks.stream().map(p -> new Seed(p.creatorId(), p.role(), p.rate())).toList();
    }

    /** Commission de la plateforme sur un total, au taux de la marque (formule d'abonnement ou standard). */
    BigDecimal feeOf(BigDecimal total, String currency, UUID brandId) {
        return commission.feeOf(total, currency, commission.percentFor(brandId));
    }

    /**
     * Aligne la commission affichée de la réservation sur celle du paiement qui vient d'être créé (la marque a pu
     * changer de formule entre la réservation et le paiement).
     */
    @Transactional
    public void syncPlatformFee(UUID bookingId, BigDecimal fee) {
        Booking b = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("booking", bookingId));
        if (b.getPlatformFee().compareTo(fee) != 0) {
            b.updateCost(b.getTotalCost(), fee);
        }
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public BookingView get(Actor actor, UUID bookingId) {
        return view(accessible(actor, bookingId), actor);
    }

    @Transactional(readOnly = true)
    public PageResponse<BookingSummaryView> list(Actor actor, BookingStatus status, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Booking> page;
        if (actor.isAdmin()) {
            page = status == null ? bookings.findAll(safe) : bookings.findByStatus(status, safe);
        } else if (actor.isBrand()) {
            UUID brandId = brands.brandIdOf(actor.userId());
            page = status == null ? bookings.findByBrandId(brandId, safe) : bookings.findByBrandIdAndStatus(brandId, status, safe);
        } else {
            UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
            page = status == null ? bookings.findForCreator(creatorId, safe) : bookings.findForCreatorAndStatus(creatorId, status, safe);
        }
        Map<UUID, Long> counts = members.findByBookingIdIn(page.getContent().stream().map(Booking::getId).toList()).stream()
                .filter(BookingMember::isActive)
                .collect(Collectors.groupingBy(BookingMember::getBookingId, Collectors.counting()));
        boolean hideCost = actor.isCreator();
        return PageResponse.from(page, b -> new BookingSummaryView(b.getId(), b.getBriefId(), b.getStatus(),
                hideCost ? null : b.getTotalCost(), b.getCurrency(), b.getShootDate(), b.getShootLocation(),
                counts.getOrDefault(b.getId(), 0L).intValue(), b.getCreatedAt(), b.getTitle(), b.getSourceType()));
    }

    @Transactional(readOnly = true)
    public List<StatusHistoryView> history(Actor actor, UUID bookingId) {
        Booking booking = accessible(actor, bookingId);
        return history.findByBookingIdOrderByChangedAtAscCreatedAtAsc(booking.getId()).stream()
                .map(h -> new StatusHistoryView(h.getFromStatus(), h.getToStatus(), h.getChangedBy(), h.getReason(), h.getChangedAt()))
                .toList();
    }

    /** Admin ; marque propriétaire ; ou créateur membre du booking. Sinon 404 (on ne révèle pas son existence). */
    private Booking accessible(Actor actor, UUID bookingId) {
        return checkAccess(actor, bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("booking", bookingId)));
    }

    private Booking checkAccess(Actor actor, Booking booking) {
        UUID bookingId = booking.getId();
        if (actor.isAdmin()) {
            return booking;
        }
        boolean allowed = actor.isBrand()
                ? booking.getBrandId().equals(brands.brandIdOf(actor.userId()))
                : members.existsByBookingIdAndCreatorId(booking.getId(), creatorProfiles.creatorIdOf(actor.userId()));
        if (!allowed) {
            throw new ResourceNotFoundException("booking", bookingId);
        }
        return booking;
    }

    private BookingView view(Booking b, Actor actor) {
        List<BookingMember> ms = members.findByBookingIdOrderByCreatedAtAsc(b.getId());
        Map<UUID, Creator> byId = creators.findAllById(ms.stream().map(BookingMember::getCreatorId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Creator::getId, c -> c));
        UUID viewerCreatorId = actor.isCreator() ? creatorProfiles.creatorIdOf(actor.userId()) : null;
        List<BookingMemberView> memberViews = ms.stream().map(m -> {
            Creator c = byId.get(m.getCreatorId());
            boolean showRate = !actor.isCreator() || m.getCreatorId().equals(viewerCreatorId);
            return new BookingMemberView(m.getId(), m.getCreatorId(), c.getDisplayName(), c.getUsername(), m.getRole(),
                    showRate ? m.getRate() : null, m.getInviteStatus(), m.getRespondedAt(), m.getExpiresAt(),
                    m.getReplacedByMemberId());
        }).toList();
        List<CreativeRole> unfilled = ms.stream().filter(this::isUnfilled).map(BookingMember::getRole).toList();
        boolean hideCost = actor.isCreator();
        return new BookingView(b.getId(), b.getBriefId(), b.getBrandId(), b.getSuggestedTeamId(), b.getCampaignProposalId(),
                b.getBookingMode(), b.getStatus(), hideCost ? null : b.getTotalCost(), b.getCurrency(),
                hideCost ? null : b.getPlatformFee(), b.getShootDate(), b.getShootLocation(), memberViews, unfilled,
                b.getCreatedAt(), b.getTitle(), b.getDeliveryDays(), b.getSourceType());
    }

    // ------------------------------------------------------------------ invitations

    @Transactional
    public BookingView accept(Actor actor, UUID bookingId, UUID memberId) {
        return respond(actor, bookingId, memberId, true);
    }

    @Transactional
    public BookingView decline(Actor actor, UUID bookingId, UUID memberId) {
        return respond(actor, bookingId, memberId, false);
    }

    private BookingView respond(Actor actor, UUID bookingId, UUID memberId, boolean accept) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the invited creator can respond");
        }
        Booking booking = lock(bookingId);
        BookingMember member = members.findByIdAndBookingId(memberId, bookingId)
                .filter(m -> m.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("booking member", memberId)); // 404 : pas d'indice sur autrui
        if (booking.getStatus() != BookingStatus.PENDING) {
            throw new ConflictException("BOOKING_NOT_PENDING", "Invitations can only be answered while the booking is PENDING");
        }
        if (member.isExpiredAt(clock.instant())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITE_EXPIRED", "This invitation has expired");
        }
        if (accept) {
            memberMachine.transition(member, MemberInviteStatus.ACCEPTED);
            if (allAccepted(booking)) {
                events.publishEvent(new MembersAcceptedEvent(booking.getId()));
            }
        } else {
            memberMachine.transition(member, MemberInviteStatus.DECLINED);
            handleLostMember(booking, member, false);
        }
        members.flush();
        return view(booking, actor);
    }

    /** Refus ou expiration : on cherche un remplaçant (même rôle, même palier), sinon le poste reste à pourvoir. */
    private void handleLostMember(Booking booking, BookingMember lost, boolean expired) {
        Optional<BookingMember> replacement = tryReplace(booking, lost);
        replacement.ifPresent(r -> lost.markReplacedBy(r.getId()));
        events.publishEvent(new CreatorDeclinedEvent(booking.getId(), lost.getId(), lost.getCreatorId(),
                replacement.map(BookingMember::getId).orElse(null), expired));
        if (replacement.isEmpty()) {
            log.info("No replacement found for {} on booking {}", lost.getRole(), booking.getId());
        }
    }

    private Optional<BookingMember> tryReplace(Booking booking, BookingMember lost) {
        if (booking.getBriefId() == null) {
            return Optional.empty(); // réservation directe : un seul créateur choisi, pas de remplaçant automatique
        }
        Brief brief = briefs.findById(booking.getBriefId()).orElseThrow();
        BudgetTier tier = creators.findById(lost.getCreatorId()).map(Creator::getBudgetTier).orElse(null);
        if (tier == null) {
            tier = brief.getBudgetTier();
        }
        if (tier == null) {
            return Optional.empty();
        }
        Set<UUID> alreadyInvolved = members.findByBookingIdOrderByCreatedAtAsc(booking.getId()).stream()
                .map(BookingMember::getCreatorId).collect(Collectors.toSet());
        BigDecimal ceiling = brief.getBudgetAmount();
        BigDecimal withoutLost = activeTotal(booking.getId()).subtract(lostRateIfActive(lost));
        for (EligibleCreator candidate : matching.eligibleCreators(brief, lost.getRole(), tier)) {
            if (alreadyInvolved.contains(candidate.creatorId())) {
                continue;
            }
            if (ceiling != null && withoutLost.add(candidate.rate()).compareTo(ceiling) > 0) {
                continue;
            }
            BookingMember replacement = members.saveAndFlush(new BookingMember(booking.getId(), candidate.creatorId(),
                    lost.getRole(), candidate.rate(),
                    clock.instant().plus(settings.getHours(PlatformSettingsService.Keys.INVITE_EXPIRY_HOURS))));
            agencyShares.freezeFor(replacement);
            BigDecimal newTotal = withoutLost.add(candidate.rate());
            booking.updateCost(newTotal, feeOf(newTotal, booking.getCurrency(), booking.getBrandId()));
            return Optional.of(replacement);
        }
        return Optional.empty();
    }

    /** Somme des tarifs des membres actifs (INVITED / ACCEPTED). */
    private BigDecimal activeTotal(UUID bookingId) {
        return members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream().filter(BookingMember::isActive)
                .map(BookingMember::getRate).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Le membre perdu n'est déjà plus « actif » (statut changé) : son tarif n'est pas dans activeTotal. */
    private BigDecimal lostRateIfActive(BookingMember lost) {
        return lost.isActive() ? lost.getRate() : BigDecimal.ZERO;
    }

    private boolean isUnfilled(BookingMember m) {
        return (m.getInviteStatus() == MemberInviteStatus.DECLINED || m.getInviteStatus() == MemberInviteStatus.EXPIRED)
                && m.getReplacedByMemberId() == null;
    }

    /** Tous les membres actifs ont accepté et aucun poste n'est vacant. */
    private boolean allAccepted(Booking booking) {
        List<BookingMember> ms = members.findByBookingIdOrderByCreatedAtAsc(booking.getId());
        boolean anyUnfilled = ms.stream().anyMatch(this::isUnfilled);
        List<BookingMember> active = ms.stream().filter(BookingMember::isActive).toList();
        return !anyUnfilled && !active.isEmpty()
                && active.stream().allMatch(m -> m.getInviteStatus() == MemberInviteStatus.ACCEPTED);
    }

    // ------------------------------------------------------------------ confirmation (paiement en phase 5)

    /**
     * PENDING → CONFIRMED : tous les membres ont accepté. Appelé par le module paiement une fois les fonds en
     * séquestre (phase 5) ; publie {@link BookingConfirmedEvent} (ouverture du chat).
     */
    @Transactional
    public void confirm(UUID bookingId, UUID changedBy) {
        Booking booking = lock(bookingId);
        if (booking.getStatus() != BookingStatus.PENDING) {
            throw new ConflictException("BOOKING_NOT_PENDING", "Only a PENDING booking can be confirmed");
        }
        if (!allAccepted(booking)) {
            throw new ConflictException("BOOKING_NOT_READY", "All members must accept before the booking is confirmed");
        }
        bookingMachine.transition(booking, BookingStatus.CONFIRMED, changedBy, "All members accepted");
        bookings.flush();
        events.publishEvent(new BookingConfirmedEvent(bookingId));
    }

    // ------------------------------------------------------------------ annulation

    /** Annulation depuis PENDING ou CONFIRMED par la marque propriétaire (ou un admin). */
    @Transactional
    public BookingView cancel(Actor actor, UUID bookingId, String reason) {
        if (actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand can cancel a booking");
        }
        Booking booking = accessibleLocked(actor, bookingId);
        bookingMachine.transition(booking, BookingStatus.CANCELLED, actor.userId(), reason);
        members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.INVITED)
                .forEach(m -> memberMachine.transition(m, MemberInviteStatus.EXPIRED));
        bookings.flush();
        events.publishEvent(new BookingCancelledEvent(bookingId, actor.userId(), reason));
        return view(booking, actor);
    }

    /**
     * Le verrou est posé AVANT tout chargement de l'entité : sinon Hibernate garderait l'état (et la version) lus
     * avant le verrou, et un changement concurrent provoquerait un conflit de version au lieu d'attendre.
     */
    private Booking accessibleLocked(Actor actor, UUID bookingId) {
        return checkAccess(actor, lock(bookingId));
    }

    private Booking lock(UUID bookingId) {
        return bookings.findByIdForUpdate(bookingId).orElseThrow(() -> new ResourceNotFoundException("booking", bookingId));
    }

    // ------------------------------------------------------------------ paiement (phase 5)

    /** Informations de paiement d'un booking : marque propriétaire ou admin uniquement. */
    @Transactional(readOnly = true)
    public BookingPaymentInfo paymentInfo(Actor actor, UUID bookingId) {
        return paymentInfoOf(actor, bookingId, false);
    }

    /** Idem, mais verrouille le booking : sérialise la création du paiement (jamais deux paiements concurrents). */
    @Transactional
    public BookingPaymentInfo paymentInfoForUpdate(Actor actor, UUID bookingId) {
        return paymentInfoOf(actor, bookingId, true);
    }

    private BookingPaymentInfo paymentInfoOf(Actor actor, UUID bookingId, boolean forUpdate) {
        if (actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand pays a booking");
        }
        Booking b = forUpdate ? accessibleLocked(actor, bookingId) : accessible(actor, bookingId);
        boolean ready = b.getStatus() == BookingStatus.PENDING && allAccepted(b);
        return new BookingPaymentInfo(b.getId(), b.getBrandId(), b.getTotalCost(), b.getPlatformFee(), b.getCurrency(),
                b.getStatus(), ready);
    }

    /** Parts des membres actifs (ceux qui ont accepté) : base des payment_splits. */
    @Transactional(readOnly = true)
    public List<MemberShare> acceptedShares(UUID bookingId) {
        return members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.ACCEPTED)
                .map(m -> new MemberShare(m.getId(), m.getCreatorId(), m.getRate())).toList();
    }

    @Transactional(readOnly = true)
    public BookingStatus statusOf(UUID bookingId) {
        return bookings.findById(bookingId).map(Booking::getStatus)
                .orElseThrow(() -> new ResourceNotFoundException("booking", bookingId));
    }

    /** Le créateur est-il membre de ce booking ? (accès à sa part de paiement) */
    @Transactional(readOnly = true)
    public boolean isMember(UUID bookingId, UUID creatorId) {
        return members.existsByBookingIdAndCreatorId(bookingId, creatorId);
    }

    // ------------------------------------------------------------------ livraison et litiges (phase 6)

    /** Accès contrôlé à un booking : admin, marque propriétaire ou créateur membre (sinon 404). */
    @Transactional(readOnly = true)
    public Booking requireAccess(Actor actor, UUID bookingId) {
        return accessible(actor, bookingId);
    }

    /** Premier upload : CONFIRMED → IN_PROGRESS (sans effet si le booking est déjà plus loin). */
    @Transactional
    public void startProduction(UUID bookingId, UUID changedBy) {
        Booking b = lock(bookingId);
        if (b.getStatus() == BookingStatus.CONFIRMED) {
            bookingMachine.transition(b, BookingStatus.IN_PROGRESS, changedBy, "First upload");
        }
    }

    /** Tous les livrables soumis : IN_PROGRESS → DELIVERED. */
    @Transactional
    public void markDelivered(UUID bookingId) {
        Booking b = lock(bookingId);
        if (b.getStatus() == BookingStatus.IN_PROGRESS) {
            bookingMachine.transition(b, BookingStatus.DELIVERED, null, "All deliveries submitted");
        }
    }

    /** Tous les livrables approuvés : DELIVERED → COMPLETED. */
    @Transactional
    public void complete(UUID bookingId) {
        Booking b = lock(bookingId);
        if (b.getStatus() == BookingStatus.DELIVERED) {
            bookingMachine.transition(b, BookingStatus.COMPLETED, null, "All deliveries approved");
        }
    }

    /** Ouverture d'un litige : IN_PROGRESS | DELIVERED → DISPUTED (les fonds sont alors gelés). */
    @Transactional
    public void markDisputed(UUID bookingId, UUID changedBy, String reason) {
        bookingMachine.transition(lock(bookingId), BookingStatus.DISPUTED, changedBy, reason);
    }

    /** Décision de l'admin : DISPUTED → COMPLETED ou CANCELLED. */
    @Transactional
    public void settleDisputedBooking(UUID bookingId, BookingStatus target, UUID adminId, String reason) {
        bookingMachine.transition(lock(bookingId), target, adminId, reason);
    }

    /** Utilisateurs concernés par un booking : la marque et les créateurs qui ont accepté. */
    public record Participants(UUID brandUserId, UUID brandId, java.util.List<UUID> creatorUserIds) {
    }

    @Transactional(readOnly = true)
    public Participants participantsOf(UUID bookingId) {
        Booking b = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("booking", bookingId));
        List<UUID> creatorUsers = members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.ACCEPTED)
                .map(m -> creators.findById(m.getCreatorId()).map(Creator::getUserId).orElse(null))
                .filter(java.util.Objects::nonNull).toList();
        return new Participants(brands.userIdOfBrand(b.getBrandId()), b.getBrandId(), creatorUsers);
    }

    /** Utilisateurs-créateurs d'un membre de booking (invitation, remplacement). */
    @Transactional(readOnly = true)
    public UUID userIdOfMember(UUID memberId) {
        return members.findById(memberId).map(m -> creators.findById(m.getCreatorId()).map(Creator::getUserId).orElse(null))
                .orElse(null);
    }

    /** Utilisateurs-créateurs invités (en attente de réponse) d'un booking. */
    @Transactional(readOnly = true)
    public java.util.List<UUID> invitedUserIds(UUID bookingId) {
        return members.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.INVITED)
                .map(m -> creators.findById(m.getCreatorId()).map(Creator::getUserId).orElse(null))
                .filter(java.util.Objects::nonNull).toList();
    }

    // ------------------------------------------------------------------ tâches planifiées

    /** Invitations sans réponse après le délai (48 h par défaut) : EXPIRED + remplacement. @return nombre traité. */
    public int expireInvites() {
        Instant now = clock.instant();
        List<UUID> ids = tx.execute(s -> members.findExpiredInvites(now).stream().map(BookingMember::getId).toList());
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                Boolean expired = tx.execute(s -> expireOne(id, now));
                if (Boolean.TRUE.equals(expired)) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.error("Could not expire invitation {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    private boolean expireOne(UUID memberId, Instant now) {
        BookingMember member = members.findById(memberId).orElse(null);
        if (member == null || !member.isExpiredAt(now)) {
            return false;
        }
        Booking booking = lock(member.getBookingId());
        if (booking.getStatus() != BookingStatus.PENDING) {
            return false;
        }
        memberMachine.transition(member, MemberInviteStatus.EXPIRED);
        handleLostMember(booking, member, true);
        members.flush();
        return true;
    }

    /** Bookings confirmés dont la date de tournage est atteinte → IN_PROGRESS. @return nombre traité. */
    public int startDueBookings() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        List<UUID> ids = tx.execute(s -> bookings.findConfirmedDueToStart(today).stream().map(Booking::getId).toList());
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                tx.executeWithoutResult(s -> {
                    Booking b = lock(id);
                    if (b.getStatus() == BookingStatus.CONFIRMED) {
                        bookingMachine.transition(b, BookingStatus.IN_PROGRESS, null, "Shoot date reached");
                    }
                });
                done++;
            } catch (RuntimeException e) {
                log.error("Could not start booking {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    /** Durée par défaut avant expiration d'une invitation (pour les tests et l'affichage). */
    public Duration inviteDuration() {
        return settings.getHours(PlatformSettingsService.Keys.INVITE_EXPIRY_HOURS);
    }
}
