package com.yougc.repository;

import com.yougc.entity.CampaignProposal;
import com.yougc.enums.ProposalStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignProposalRepository extends JpaRepository<CampaignProposal, UUID> {

    List<CampaignProposal> findByBriefIdOrderByTotalCostAsc(UUID briefId);

    Optional<CampaignProposal> findByIdAndBriefId(UUID id, UUID briefId);

    boolean existsByBriefIdAndStatus(UUID briefId, ProposalStatus status);

    boolean existsByBriefId(UUID briefId);
}
