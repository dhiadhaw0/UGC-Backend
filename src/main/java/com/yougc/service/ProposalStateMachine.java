package com.yougc.service;

import com.yougc.entity.CampaignProposal;
import com.yougc.entity.SuggestedTeam;
import com.yougc.enums.ProposalStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/** Seule classe autorisée à changer le statut d'une équipe suggérée ou d'une proposition de campagne. */
@Component
public class ProposalStateMachine {

    private static final Map<ProposalStatus, Set<ProposalStatus>> ALLOWED = Map.of(
            ProposalStatus.PENDING, Set.of(ProposalStatus.ACCEPTED, ProposalStatus.REJECTED),
            ProposalStatus.ACCEPTED, Set.of(),
            ProposalStatus.REJECTED, Set.of());

    public boolean canTransition(ProposalStatus from, ProposalStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public ProposalStatus transition(SuggestedTeam team, ProposalStatus to) {
        ProposalStatus from = team.getStatus();
        check("SuggestedTeam", from, to);
        team.applyStatus(to);
        return from;
    }

    public ProposalStatus transition(CampaignProposal proposal, ProposalStatus to) {
        ProposalStatus from = proposal.getStatus();
        check("CampaignProposal", from, to);
        proposal.applyStatus(to);
        return from;
    }

    private void check(String entity, ProposalStatus from, ProposalStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException(entity, from, to);
        }
    }
}
