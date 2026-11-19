package com.yougc.repository;

import com.yougc.entity.CampaignSizeSpec;
import com.yougc.enums.CampaignSize;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignSizeSpecRepository extends JpaRepository<CampaignSizeSpec, UUID> {

    List<CampaignSizeSpec> findAllByOrderByMinBudgetAsc();

    Optional<CampaignSizeSpec> findBySize(CampaignSize size);
}
