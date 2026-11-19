package com.yougc.repository;

import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CampaignStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UgcCampaignRepository extends JpaRepository<UgcCampaign, UUID> {

    Page<UgcCampaign> findByBrandId(UUID brandId, Pageable pageable);

    Page<UgcCampaign> findByBrandIdAndStatus(UUID brandId, CampaignStatus status, Pageable pageable);

    Page<UgcCampaign> findByStatus(CampaignStatus status, Pageable pageable);

    /** Verrou pessimiste : sérialise les changements de statut et les décisions sur une même campagne. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from UgcCampaign c where c.id = :id")
    Optional<UgcCampaign> findByIdForUpdate(@Param("id") UUID id);
}
