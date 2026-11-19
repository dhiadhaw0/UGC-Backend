package com.yougc.repository;

import com.yougc.entity.SuggestedTeam;
import com.yougc.enums.ProposalSource;
import com.yougc.enums.ProposalStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SuggestedTeamRepository extends JpaRepository<SuggestedTeam, UUID> {

    List<SuggestedTeam> findByBriefIdOrderByBudgetTierAscCreatedAtAsc(UUID briefId);

    Optional<SuggestedTeam> findByIdAndBriefId(UUID id, UUID briefId);

    boolean existsByBriefIdAndGeneratedBy(UUID briefId, ProposalSource generatedBy);

    boolean existsByBriefIdAndStatus(UUID briefId, ProposalStatus status);

    Optional<SuggestedTeam> findFirstByBriefIdAndNameAndStatus(UUID briefId, String name, ProposalStatus status);
}
