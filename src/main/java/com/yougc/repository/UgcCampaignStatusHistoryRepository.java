package com.yougc.repository;

import com.yougc.entity.UgcCampaignStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UgcCampaignStatusHistoryRepository extends JpaRepository<UgcCampaignStatusHistory, UUID> {

    List<UgcCampaignStatusHistory> findByCampaignIdOrderByChangedAtAsc(UUID campaignId);
}
