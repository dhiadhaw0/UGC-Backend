package com.yougc.service;

import com.yougc.dto.MatchingDtos.CampaignProposalView;
import com.yougc.entity.Brief;
import com.yougc.entity.CampaignProposal;
import com.yougc.entity.CampaignSizeSpec;
import com.yougc.entity.SizeRole;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BookingMode;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.ProposalStatus;
import com.yougc.event.ProposalSelectedEvent;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BriefRepository;
import com.yougc.repository.CampaignProposalRepository;
import com.yougc.service.BudgetService.RoleQuantity;
import com.yougc.util.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Campagnes S / M / L (M07) : 2 à 3 propositions (une par palier faisable) avec budget, description des
 * livrables et équipe type, calculées à partir de la taille choisie dans le brief.
 */
@Service
public class CampaignProposalService {

    private static final Map<BudgetTier, String> LABELS = Map.of(
            BudgetTier.BUDGET_FRIENDLY, "Essentiel",
            BudgetTier.STANDARD, "Équilibrée",
            BudgetTier.PREMIUM, "Premium");

    private final CampaignProposalRepository proposals;
    private final BriefRepository briefs;
    private final BrandProfileService brands;
    private final CatalogService catalog;
    private final BudgetService budget;
    private final ProposalStateMachine proposalMachine;
    private final BriefStateMachine briefMachine;
    private final ApplicationEventPublisher events;

    public CampaignProposalService(CampaignProposalRepository proposals, BriefRepository briefs,
                                   BrandProfileService brands, CatalogService catalog, BudgetService budget,
                                   ProposalStateMachine proposalMachine, BriefStateMachine briefMachine,
                                   ApplicationEventPublisher events) {
        this.proposals = proposals;
        this.briefs = briefs;
        this.brands = brands;
        this.catalog = catalog;
        this.budget = budget;
        this.proposalMachine = proposalMachine;
        this.briefMachine = briefMachine;
        this.events = events;
    }

    /** Génère les propositions d'un brief de campagne soumis (idempotent). */
    @Transactional
    public List<CampaignProposal> generate(Brief brief) {
        if (brief.getStatus() != BriefStatus.SUBMITTED || brief.getCampaignSize() == null
                || brief.getBudgetAmount() == null) {
            return proposals.findByBriefIdOrderByTotalCostAsc(brief.getId());
        }
        if (proposals.existsByBriefId(brief.getId())) {
            return proposals.findByBriefIdOrderByTotalCostAsc(brief.getId());
        }
        CampaignSizeSpec spec = catalog.findCampaignSize(brief.getCampaignSize()).orElse(null);
        if (spec == null) {
            return List.of();
        }
        List<RoleQuantity> team = spec.getRoles().stream()
                .sorted(Comparator.comparing(SizeRole::role))
                .map(r -> new RoleQuantity(r.role(), r.quantity()))
                .toList();

        for (BudgetTier tier : BudgetTier.values()) {
            Money floor = budget.minimumCost(team, tier);
            if (floor.amount().compareTo(brief.getBudgetAmount()) > 0) {
                continue; // ce palier ne tient pas dans le budget
            }
            BigDecimal cost = budget.midpointCost(team, tier).amount().min(brief.getBudgetAmount());
            cost = cost.max(floor.amount());
            proposals.save(new CampaignProposal(brief.getId(), spec.getId(),
                    "Campagne " + spec.getSize() + " — " + LABELS.get(tier), tier, cost,
                    describe(spec, team, tier, cost)));
        }
        List<CampaignProposal> created = proposals.findByBriefIdOrderByTotalCostAsc(brief.getId());
        if (!created.isEmpty()) {
            briefMachine.transition(brief, BriefStatus.MATCHED);
        }
        return created;
    }

    @Transactional
    public List<CampaignProposalView> list(UUID userId, UUID briefId) {
        Brief brief = owned(userId, briefId);
        if (brief.getStatus() == BriefStatus.SUBMITTED && brief.getBookingMode() == BookingMode.SUGGEST) {
            generate(brief); // à la demande si rien n'a pu être généré à la soumission
        }
        return proposals.findByBriefIdOrderByTotalCostAsc(briefId).stream().map(this::toView).toList();
    }

    @Transactional
    public CampaignProposalView select(UUID userId, UUID briefId, UUID proposalId) {
        Brief brief = owned(userId, briefId);
        CampaignProposal proposal = proposals.findByIdAndBriefId(proposalId, briefId)
                .orElseThrow(() -> new ResourceNotFoundException("campaign proposal", proposalId));
        if (proposals.existsByBriefIdAndStatus(briefId, ProposalStatus.ACCEPTED)) {
            throw new ConflictException("PROPOSAL_ALREADY_SELECTED", "A proposal was already selected for this brief");
        }
        if (brief.getStatus() != BriefStatus.MATCHED) {
            throw new ConflictException("BRIEF_NOT_MATCHED", "A proposal can only be selected on a MATCHED brief");
        }
        proposalMachine.transition(proposal, ProposalStatus.ACCEPTED);
        proposals.findByBriefIdOrderByTotalCostAsc(briefId).stream()
                .filter(p -> !p.getId().equals(proposalId) && p.getStatus() == ProposalStatus.PENDING)
                .forEach(p -> proposalMachine.transition(p, ProposalStatus.REJECTED));
        proposals.flush();
        events.publishEvent(new ProposalSelectedEvent(briefId, proposalId, ProposalSelectedEvent.Kind.CAMPAIGN));
        return toView(proposal);
    }

    private String describe(CampaignSizeSpec spec, List<RoleQuantity> team, BudgetTier tier, BigDecimal cost) {
        String crew = team.stream().map(r -> r.quantity() + "× " + r.role()).collect(Collectors.joining(", "));
        return "Livrables : " + spec.getMinPhotos() + "–" + spec.getMaxPhotos() + " photos, "
                + spec.getMinVideos() + "–" + spec.getMaxVideos() + " vidéos. Équipe type (" + tier + ") : " + crew
                + ". Budget estimé : " + cost.toPlainString() + " " + spec.getCurrency() + ".";
    }

    private Brief owned(UUID userId, UUID briefId) {
        return briefs.findByIdAndBrandId(briefId, brands.brandIdOf(userId))
                .orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
    }

    private CampaignProposalView toView(CampaignProposal p) {
        CampaignSizeSpec spec = catalog.listCampaignSpecs().stream()
                .filter(s -> s.getId().equals(p.getCampaignSizeId())).findFirst().orElseThrow();
        return new CampaignProposalView(p.getId(), p.getBriefId(), spec.getSize(), p.getName(), p.getBudgetTier(),
                p.getMoodboardUrl(), p.getTotalCost(), p.getCurrency(), p.getDeliverablesDescription(), p.getStatus());
    }
}
