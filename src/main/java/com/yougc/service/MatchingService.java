package com.yougc.service;

import com.yougc.dto.MatchingDtos.BasketView;
import com.yougc.dto.MatchingDtos.CuratedTeamRequest;
import com.yougc.dto.MatchingDtos.MemberSelection;
import com.yougc.dto.MatchingDtos.TeamMemberView;
import com.yougc.dto.MatchingDtos.TeamView;
import com.yougc.entity.Brief;
import com.yougc.entity.Creator;
import com.yougc.entity.DefaultRole;
import com.yougc.entity.ProductionType;
import com.yougc.entity.SuggestedTeam;
import com.yougc.entity.SuggestedTeamMember;
import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProposalSource;
import com.yougc.enums.ProposalStatus;
import com.yougc.enums.VerificationStatus;
import com.yougc.event.ProposalSelectedEvent;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.repository.AvailabilityRepository;
import com.yougc.repository.BriefRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.SuggestedTeamMemberRepository;
import com.yougc.repository.SuggestedTeamRepository;
import com.yougc.service.TeamBuilderService.Candidate;
import com.yougc.service.TeamBuilderService.Pick;
import com.yougc.dto.Commands.CreatorSearchCriteria;
import com.yougc.util.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Matching par règles, sans IA (M06) :
 * <ul>
 *   <li>SUGGEST : 3 équipes (une par palier) générées à la soumission du brief ;</li>
 *   <li>BUILD : panier d'équipe de la marque avec total en direct ;</li>
 *   <li>CURATED : équipes sur mesure rédigées par un admin (avec moodboard).</li>
 * </ul>
 * Un créateur n'est proposé que s'il est vérifié, disponible (drapeau + aucune période bloquée sur la timeline),
 * du bon palier, et si le coût total de l'équipe respecte le budget du brief.
 */
@Service
public class MatchingService {

    static final String BASKET_NAME = "Your team (BUILD)";
    private static final int MAX_CANDIDATES_PER_ROLE = 300;
    private static final int MAX_TEAM_SIZE = 8;

    private final BriefRepository briefs;
    private final BrandProfileService brands;
    private final CatalogService catalog;
    private final BudgetService budget;
    private final CreatorRepository creators;
    private final AvailabilityRepository availability;
    private final TeamBuilderService builder;
    private final ScoringService scoring;
    private final SuggestedTeamRepository teams;
    private final SuggestedTeamMemberRepository members;
    private final ProposalStateMachine proposalMachine;
    private final BriefStateMachine briefMachine;
    private final CampaignProposalService campaigns;
    private final ApplicationEventPublisher events;
    private final PayoutAccountService payouts;

    public MatchingService(BriefRepository briefs, BrandProfileService brands, CatalogService catalog,
                           BudgetService budget, CreatorRepository creators, AvailabilityRepository availability,
                           TeamBuilderService builder, ScoringService scoring, SuggestedTeamRepository teams,
                           SuggestedTeamMemberRepository members, ProposalStateMachine proposalMachine,
                           BriefStateMachine briefMachine, CampaignProposalService campaigns,
                           ApplicationEventPublisher events, PayoutAccountService payouts) {
        this.briefs = briefs;
        this.brands = brands;
        this.catalog = catalog;
        this.budget = budget;
        this.creators = creators;
        this.availability = availability;
        this.builder = builder;
        this.scoring = scoring;
        this.teams = teams;
        this.members = members;
        this.proposalMachine = proposalMachine;
        this.briefMachine = briefMachine;
        this.campaigns = campaigns;
        this.events = events;
        this.payouts = payouts;
    }

    // ---------------------------------------------------------------- SUGGEST

    /** Appelé à la soumission d'un brief (événement) : génère les équipes ou les propositions de campagne. */
    @Transactional
    public void generateForSubmittedBrief(UUID briefId) {
        Brief brief = briefs.findById(briefId).orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
        generate(brief);
    }

    /** Équipes de la marque pour ce brief ; si rien n'a encore été généré, tentative à la demande. */
    @Transactional
    public List<TeamView> suggestedTeams(UUID userId, UUID briefId) {
        Brief brief = owned(userId, briefId);
        if (teams.findByBriefIdOrderByBudgetTierAscCreatedAtAsc(briefId).isEmpty()
                && brief.getStatus() == BriefStatus.SUBMITTED && brief.getBookingMode() == BookingMode.SUGGEST) {
            generateTeams(brief);
        }
        return viewsOf(teams.findByBriefIdOrderByBudgetTierAscCreatedAtAsc(briefId));
    }

    private void generate(Brief brief) {
        if (brief.getStatus() != BriefStatus.SUBMITTED || brief.getBookingMode() != BookingMode.SUGGEST
                || brief.getProductionTypeId() == null) {
            return;
        }
        ProductionType type = catalog.findProductionType(brief.getProductionTypeId());
        if (type.isCampaign()) {
            campaigns.generate(brief);
        } else {
            generateTeams(brief);
        }
    }

    /** 3 propositions, une par palier de budget, quand une équipe complète tient dans le budget. */
    void generateTeams(Brief brief) {
        if (teams.existsByBriefIdAndGeneratedBy(brief.getId(), ProposalSource.RULES)) {
            return;
        }
        ProductionType type = catalog.findProductionType(brief.getProductionTypeId());
        List<CreativeRole> slots = type.getDefaultRoles().stream()
                .filter(DefaultRole::required)
                .sorted(Comparator.comparing(DefaultRole::role))
                .flatMap(r -> java.util.stream.IntStream.range(0, r.quantity()).mapToObj(i -> r.role()))
                .toList();
        Set<CreativeRole> distinctRoles = new HashSet<>(slots);

        int created = 0;
        for (BudgetTier tier : BudgetTier.values()) {
            Map<CreativeRole, List<Ranked>> ranked = new EnumMap<>(CreativeRole.class);
            Map<CreativeRole, List<Candidate>> candidates = new EnumMap<>(CreativeRole.class);
            Map<UUID, Creator> byId = new HashMap<>();
            for (CreativeRole role : distinctRoles) {
                List<Ranked> list = rankedCandidates(brief, role, tier);
                ranked.put(role, list);
                candidates.put(role, list.stream().map(r -> new Candidate(r.creator().getId(), r.rate())).toList());
                list.forEach(r -> byId.put(r.creator().getId(), r.creator()));
            }
            Optional<List<Pick>> picks = builder.build(slots, candidates, brief.getBudgetAmount());
            if (picks.isPresent()) {
                persistTeam(brief, tier, picks.get(), byId, ProposalSource.RULES, null, null, null);
                created++;
            }
        }
        if (created > 0) {
            briefMachine.transition(brief, BriefStatus.MATCHED);
        }
    }

    /** Un créateur éligible et le tarif retenu pour une mission. */
    public record EligibleCreator(UUID creatorId, BigDecimal rate) {
    }

    /** Créateurs éligibles pour un rôle et un palier sur la timeline du brief, du meilleur au moins bon. */
    @Transactional(readOnly = true)
    public List<EligibleCreator> eligibleCreators(Brief brief, CreativeRole role, BudgetTier tier) {
        return rankedCandidates(brief, role, tier).stream()
                .map(r -> new EligibleCreator(r.creator().getId(), r.rate())).toList();
    }

    /** Compose une équipe pour des postes donnés dans un budget (utilisé pour les propositions de campagne). */
    @Transactional(readOnly = true)
    public Optional<List<Pick>> composeTeam(Brief brief, List<CreativeRole> slots, BudgetTier tier, BigDecimal budget) {
        Map<CreativeRole, List<Candidate>> candidates = new EnumMap<>(CreativeRole.class);
        for (CreativeRole role : new HashSet<>(slots)) {
            candidates.put(role, rankedCandidates(brief, role, tier).stream()
                    .map(r -> new Candidate(r.creator().getId(), r.rate())).toList());
        }
        return builder.build(slots, candidates, budget);
    }

    private record Ranked(Creator creator, BigDecimal rate, int proximity) {
    }

    /** Créateurs éligibles pour un rôle et un palier, triés par note puis proximité puis tarif. */
    private List<Ranked> rankedCandidates(Brief brief, CreativeRole role, BudgetTier tier) {
        CreatorSearchCriteria criteria = new CreatorSearchCriteria(role, null, tier, null, null, true,
                brief.getTimelineStart(), brief.getTimelineEnd(), null, null, null, null, null, null, null);
        List<Creator> found = creators.findAll(CreatorSearchService.toSpecification(criteria),
                PageRequest.of(0, MAX_CANDIDATES_PER_ROLE, Sort.by(Sort.Direction.DESC, "ratingAvg").and(Sort.by("id"))))
                .getContent();
        // Un créateur sans compte Stripe Connect payouts_enabled ne peut pas être proposé (spec section 10).
        Set<UUID> payable = payouts.payableOf(found.stream().map(Creator::getId).toList());
        List<Ranked> ranked = new ArrayList<>();
        for (Creator c : found) {
            BigDecimal rate = quoteOf(c);
            if (rate != null && payable.contains(c.getId())) {
                ranked.add(new Ranked(c, rate, proximity(brief.getLocation(), c.getLocation())));
            }
        }
        ranked.sort(Comparator.comparing((Ranked r) -> r.creator().getRatingAvg()).reversed()
                .thenComparing(Comparator.comparingInt(Ranked::proximity).reversed())
                .thenComparing(Ranked::rate)
                .thenComparing(r -> r.creator().getId()));
        return ranked;
    }

    /** Tarif retenu pour une mission : le bas de la fourchette du créateur (à défaut, le haut). */
    static BigDecimal quoteOf(Creator c) {
        return c.getRateMin() != null ? c.getRateMin() : c.getRateMax();
    }

    /** 2 = même lieu, 1 = lieux qui se contiennent (ex. « Paris » / « Paris 11e »), 0 = sinon. */
    static int proximity(String briefLocation, String creatorLocation) {
        if (briefLocation == null || creatorLocation == null || briefLocation.isBlank() || creatorLocation.isBlank()) {
            return 0;
        }
        String a = briefLocation.trim().toLowerCase(Locale.ROOT);
        String b = creatorLocation.trim().toLowerCase(Locale.ROOT);
        if (a.equals(b)) {
            return 2;
        }
        return a.contains(b) || b.contains(a) ? 1 : 0;
    }

    private SuggestedTeam persistTeam(Brief brief, BudgetTier tier, List<Pick> picks, Map<UUID, Creator> byId,
                                      ProposalSource source, String name, String description, String moodboardUrl) {
        Money total = budget.estimateTeamCost(picks.stream()
                .map(p -> new BudgetService.TeamLine(p.role(), 1, p.rate())).toList());
        double avg = picks.stream()
                .mapToDouble(p -> scoring.score(brief, byId.get(p.creatorId()), p.role()).score())
                .average().orElse(0.0);
        BigDecimal score = BigDecimal.valueOf(avg).setScale(4, RoundingMode.HALF_UP);
        String teamName = name != null ? name : "Équipe " + tier;
        String teamDescription = description != null ? description : describe(picks, total);
        SuggestedTeam team = teams.save(new SuggestedTeam(brief.getId(), teamName, teamDescription, total.amount(),
                tier, moodboardUrl, score, source));
        members.saveAll(picks.stream()
                .map(p -> new SuggestedTeamMember(team.getId(), p.creatorId(), p.role(), p.rate())).toList());
        return team;
    }

    private static String describe(List<Pick> picks, Money total) {
        Map<CreativeRole, Long> counts = picks.stream()
                .collect(Collectors.groupingBy(Pick::role, LinkedHashMap::new, Collectors.counting()));
        String crew = counts.entrySet().stream().map(e -> e.getValue() + "× " + e.getKey()).collect(Collectors.joining(", "));
        return crew + " — total " + total.amount().toPlainString() + " " + total.currency();
    }

    // ---------------------------------------------------------------- sélection

    @Transactional
    public TeamView select(UUID userId, UUID briefId, UUID teamId) {
        Brief brief = owned(userId, briefId);
        SuggestedTeam team = teams.findByIdAndBriefId(teamId, briefId)
                .orElseThrow(() -> new ResourceNotFoundException("suggested team", teamId));
        if (teams.existsByBriefIdAndStatus(briefId, ProposalStatus.ACCEPTED)) {
            throw new ConflictException("PROPOSAL_ALREADY_SELECTED", "A team was already selected for this brief");
        }
        if (brief.getStatus() != BriefStatus.MATCHED) {
            throw new ConflictException("BRIEF_NOT_MATCHED", "A team can only be selected on a MATCHED brief");
        }
        proposalMachine.transition(team, ProposalStatus.ACCEPTED);
        teams.findByBriefIdOrderByBudgetTierAscCreatedAtAsc(briefId).stream()
                .filter(t -> !t.getId().equals(teamId) && t.getStatus() == ProposalStatus.PENDING)
                .forEach(t -> proposalMachine.transition(t, ProposalStatus.REJECTED));
        teams.flush();
        events.publishEvent(new ProposalSelectedEvent(briefId, teamId, ProposalSelectedEvent.Kind.TEAM));
        return viewsOf(List.of(team)).get(0);
    }

    // ---------------------------------------------------------------- BUILD

    /** Enregistre le panier BUILD (remplace le précédent) et renvoie le total en direct. */
    @Transactional
    public BasketView saveBasket(UUID userId, UUID briefId, List<MemberSelection> selection) {
        Brief brief = owned(userId, briefId);
        if (teams.existsByBriefIdAndStatus(briefId, ProposalStatus.ACCEPTED)) {
            throw new ConflictException("PROPOSAL_ALREADY_SELECTED", "A team was already selected for this brief");
        }
        if (brief.getBookingMode() != BookingMode.BUILD) {
            throw new ConflictException("BOOKING_MODE_MISMATCH", "This brief uses booking mode " + brief.getBookingMode());
        }
        if (brief.getStatus() != BriefStatus.SUBMITTED && brief.getStatus() != BriefStatus.MATCHED) {
            throw new ConflictException("BRIEF_NOT_SUBMITTED", "The brief must be SUBMITTED to build a team");
        }
        List<Resolved> resolved = resolveMembers(brief, selection);
        List<Pick> picks = resolved.stream().map(r -> new Pick(r.creator().getId(), r.role(), r.rate())).toList();

        Optional<SuggestedTeam> existing = teams.findFirstByBriefIdAndNameAndStatus(briefId, BASKET_NAME, ProposalStatus.PENDING);
        Map<UUID, Creator> byId = resolved.stream().collect(Collectors.toMap(r -> r.creator().getId(), Resolved::creator, (a, b) -> a));
        SuggestedTeam team;
        if (existing.isPresent()) {
            team = existing.get();
            members.deleteAllByTeamId(team.getId());
            Money total = budget.estimateTeamCost(picks.stream().map(p -> new BudgetService.TeamLine(p.role(), 1, p.rate())).toList());
            double avg = picks.stream().mapToDouble(p -> scoring.score(brief, byId.get(p.creatorId()), p.role()).score()).average().orElse(0);
            team.replaceContent(describe(picks, total), total.amount(), BigDecimal.valueOf(avg).setScale(4, RoundingMode.HALF_UP));
            members.saveAll(picks.stream().map(p -> new SuggestedTeamMember(team.getId(), p.creatorId(), p.role(), p.rate())).toList());
        } else {
            team = persistTeam(brief, brief.getBudgetTier(), picks, byId, ProposalSource.RULES, BASKET_NAME, null, null);
        }
        if (brief.getStatus() == BriefStatus.SUBMITTED) {
            briefMachine.transition(brief, BriefStatus.MATCHED);
        }
        teams.flush();
        TeamView view = viewsOf(List.of(team)).get(0);
        BigDecimal remaining = brief.getBudgetAmount().subtract(view.totalCost());
        return new BasketView(view, brief.getBudgetAmount(), remaining, remaining.signum() >= 0);
    }

    // ---------------------------------------------------------------- CURATED (admin)

    @Transactional
    public TeamView createCurated(UUID briefId, CuratedTeamRequest request) {
        Brief brief = briefs.findById(briefId).orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
        if (teams.existsByBriefIdAndStatus(briefId, ProposalStatus.ACCEPTED)) {
            throw new ConflictException("PROPOSAL_ALREADY_SELECTED", "A team was already selected for this brief");
        }
        if (brief.getBookingMode() != BookingMode.CURATED) {
            throw new ConflictException("BOOKING_MODE_MISMATCH", "This brief uses booking mode " + brief.getBookingMode());
        }
        if (brief.getStatus() != BriefStatus.SUBMITTED && brief.getStatus() != BriefStatus.MATCHED) {
            throw new ConflictException("BRIEF_NOT_SUBMITTED", "The brief must be SUBMITTED to receive curated teams");
        }
        List<Resolved> resolved = resolveMembers(brief, request.members());
        List<Pick> picks = resolved.stream().map(r -> new Pick(r.creator().getId(), r.role(), r.rate())).toList();
        Map<UUID, Creator> byId = resolved.stream().collect(Collectors.toMap(r -> r.creator().getId(), Resolved::creator, (a, b) -> a));
        SuggestedTeam team = persistTeam(brief, brief.getBudgetTier(), picks, byId, ProposalSource.ADMIN,
                request.name().trim(), request.description(), emptyToNull(request.moodboardUrl()));
        if (brief.getStatus() == BriefStatus.SUBMITTED) {
            briefMachine.transition(brief, BriefStatus.MATCHED);
        }
        teams.flush();
        return viewsOf(List.of(team)).get(0);
    }

    // ---------------------------------------------------------------- validation des membres

    private record Resolved(Creator creator, CreativeRole role, BigDecimal rate) {
    }

    /** Vérifie chaque membre (existe, vérifié, rôle proposé, disponible, tarif connu, pas de doublon). */
    private List<Resolved> resolveMembers(Brief brief, List<MemberSelection> selection) {
        List<Violation> errors = new ArrayList<>();
        if (selection.isEmpty() || selection.size() > MAX_TEAM_SIZE) {
            errors.add(new Violation("members", "TEAM_SIZE_INVALID", "A team has between 1 and " + MAX_TEAM_SIZE + " members"));
        }
        Map<UUID, Creator> found = creators.findAllById(selection.stream().map(MemberSelection::creatorId).toList())
                .stream().collect(Collectors.toMap(Creator::getId, c -> c));
        List<Resolved> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < selection.size(); i++) {
            MemberSelection m = selection.get(i);
            String field = "members[" + i + "]";
            Creator c = found.get(m.creatorId());
            if (c == null || c.isDeleted()) {
                errors.add(new Violation(field, "CREATOR_NOT_FOUND", "Unknown creator"));
                continue;
            }
            if (!seen.add(c.getId())) {
                errors.add(new Violation(field, "DUPLICATE_MEMBER", "A creator can only appear once in a team"));
                continue;
            }
            if (c.getVerificationStatus() != VerificationStatus.VERIFIED) {
                errors.add(new Violation(field, "CREATOR_NOT_VERIFIED", c.getDisplayName() + " is not verified"));
            } else if (c.getPrimaryRole() != m.role() && !c.getSecondaryRoles().contains(m.role())) {
                errors.add(new Violation(field, "ROLE_NOT_OFFERED", c.getDisplayName() + " does not offer the role " + m.role()));
            } else if (!payouts.isPayable(c.getId())) {
                errors.add(new Violation(field, "CREATOR_NOT_PAYABLE", c.getDisplayName() + " has not finished the payout onboarding"));
            } else if (!c.isAvailable() || (brief.getTimelineStart() != null && brief.getTimelineEnd() != null
                    && availability.isBlocked(c.getId(), brief.getTimelineStart(), brief.getTimelineEnd()))) {
                errors.add(new Violation(field, "CREATOR_UNAVAILABLE", c.getDisplayName() + " is not available for this timeline"));
            } else if (quoteOf(c) == null) {
                errors.add(new Violation(field, "RATE_MISSING", c.getDisplayName() + " has not set a rate"));
            } else {
                out.add(new Resolved(c, m.role(), quoteOf(c)));
            }
        }
        if (!errors.isEmpty()) {
            throw new RuleViolationException("TEAM_INVALID", "The team cannot be built: please fix the listed members", errors);
        }
        return out;
    }

    // ---------------------------------------------------------------- vues

    private List<TeamView> viewsOf(List<SuggestedTeam> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<SuggestedTeamMember>> byTeam = members
                .findBySuggestedTeamIdIn(list.stream().map(SuggestedTeam::getId).toList()).stream()
                .collect(Collectors.groupingBy(SuggestedTeamMember::getSuggestedTeamId));
        Map<UUID, Creator> creatorsById = creators.findAllById(byTeam.values().stream()
                .flatMap(List::stream).map(SuggestedTeamMember::getCreatorId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Creator::getId, c -> c));
        return list.stream().map(t -> {
            List<TeamMemberView> memberViews = byTeam.getOrDefault(t.getId(), List.of()).stream()
                    .sorted(Comparator.comparing(SuggestedTeamMember::getRole).thenComparing(SuggestedTeamMember::getCreatorId))
                    .map(m -> {
                        Creator c = creatorsById.get(m.getCreatorId());
                        return new TeamMemberView(m.getCreatorId(), c.getDisplayName(), c.getUsername(), m.getRole(),
                                m.getRate(), c.getLocation(), c.getRatingAvg(), c.getRatingCount());
                    }).toList();
            return new TeamView(t.getId(), t.getBriefId(), t.getName(), t.getDescription(), t.getTotalCost(),
                    t.getCurrency(), t.getBudgetTier(), t.getMoodboardUrl(), t.getScore(), t.getStatus(),
                    t.getGeneratedBy(), memberViews);
        }).toList();
    }

    private Brief owned(UUID userId, UUID briefId) {
        return briefs.findByIdAndBrandId(briefId, brands.brandIdOf(userId))
                .orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
