package com.yougc.repository;

import com.yougc.entity.UgcInsight;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UgcInsightRepository extends JpaRepository<UgcInsight, UUID> {

    /** Tous les instantanés de ces créateurs de campagne, les plus récents d'abord. */
    List<UgcInsight> findByCampaignCreatorIdInOrderByFetchedAtDescIdDesc(Collection<UUID> campaignCreatorIds);

    Optional<UgcInsight> findFirstByCampaignCreatorIdOrderByFetchedAtDescIdDesc(UUID campaignCreatorId);

    List<UgcInsight> findByCampaignCreatorIdOrderByFetchedAtAscIdAsc(UUID campaignCreatorId);
}
