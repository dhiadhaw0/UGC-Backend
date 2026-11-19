package com.yougc.repository;

import com.yougc.entity.UgcShipping;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UgcShippingRepository extends JpaRepository<UgcShipping, UUID> {

    Optional<UgcShipping> findByCampaignCreatorId(UUID campaignCreatorId);

    List<UgcShipping> findByCampaignCreatorIdIn(Collection<UUID> campaignCreatorIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UgcShipping s where s.campaignCreatorId = :campaignCreatorId")
    Optional<UgcShipping> findByCampaignCreatorIdForUpdate(@Param("campaignCreatorId") UUID campaignCreatorId);
}
