package com.yougc.repository;

import com.yougc.entity.UgcBrief;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UgcBriefRepository extends JpaRepository<UgcBrief, UUID> {

    Optional<UgcBrief> findByCampaignId(UUID campaignId);

    List<UgcBrief> findByCampaignIdIn(Collection<UUID> campaignIds);
}
