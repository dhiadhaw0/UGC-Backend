package com.yougc.controller;

import com.yougc.dto.MatchingDtos.BasketRequest;
import com.yougc.dto.MatchingDtos.BasketView;
import com.yougc.dto.MatchingDtos.CampaignProposalView;
import com.yougc.dto.MatchingDtos.TeamView;
import com.yougc.security.CurrentUser;
import com.yougc.service.CampaignProposalService;
import com.yougc.service.MatchingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Propositions d'équipes (SUGGEST / BUILD / CURATED) et de campagnes pour un brief de la marque connectée. */
@RestController
@RequestMapping("/api/v1/briefs/{briefId}")
@PreAuthorize("hasRole('BRAND')")
@Tag(name = "matching")
public class MatchingController {

    private final MatchingService matching;
    private final CampaignProposalService campaigns;

    public MatchingController(MatchingService matching, CampaignProposalService campaigns) {
        this.matching = matching;
        this.campaigns = campaigns;
    }

    @GetMapping("/suggested-teams")
    @Operation(summary = "Équipes proposées pour le brief (3 par règles en SUGGEST, sur mesure en CURATED, panier en BUILD)")
    public List<TeamView> suggestedTeams(@PathVariable UUID briefId) {
        return matching.suggestedTeams(CurrentUser.id(), briefId);
    }

    @PostMapping("/suggested-teams/{teamId}/select")
    @Operation(summary = "Choisit une équipe (les autres sont rejetées) ; déclenche la création du booking")
    public TeamView select(@PathVariable UUID briefId, @PathVariable UUID teamId) {
        return matching.select(CurrentUser.id(), briefId, teamId);
    }

    @PostMapping("/team")
    @Operation(summary = "BUILD : enregistre le panier d'équipe et renvoie le total en direct face au budget")
    public BasketView basket(@PathVariable UUID briefId, @Valid @RequestBody BasketRequest request) {
        return matching.saveBasket(CurrentUser.id(), briefId, request.members());
    }

    @GetMapping("/campaign-proposals")
    @Operation(summary = "Propositions de campagne S/M/L (2 à 3) avec budget et livrables")
    public List<CampaignProposalView> campaignProposals(@PathVariable UUID briefId) {
        return campaigns.list(CurrentUser.id(), briefId);
    }

    @PostMapping("/campaign-proposals/{proposalId}/select")
    @Operation(summary = "Choisit une proposition de campagne (les autres sont rejetées)")
    public CampaignProposalView selectCampaign(@PathVariable UUID briefId, @PathVariable UUID proposalId) {
        return campaigns.select(CurrentUser.id(), briefId, proposalId);
    }
}
