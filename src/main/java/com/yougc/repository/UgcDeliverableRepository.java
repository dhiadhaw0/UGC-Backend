package com.yougc.repository;

import com.yougc.entity.UgcDeliverable;
import com.yougc.enums.DeliverableType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UgcDeliverableRepository extends JpaRepository<UgcDeliverable, UUID> {

    List<UgcDeliverable> findByCampaignCreatorIdOrderByUploadedAtAsc(UUID campaignCreatorId);

    List<UgcDeliverable> findByCampaignCreatorIdIn(Collection<UUID> campaignCreatorIds);

    Optional<UgcDeliverable> findByCampaignCreatorIdAndType(UUID campaignCreatorId, DeliverableType type);

    boolean existsByStorageKey(String storageKey);

    /** Verrou pessimiste : l'approbation manuelle et l'approbation automatique ne peuvent pas se croiser. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from UgcDeliverable d where d.id = :id")
    Optional<UgcDeliverable> findByIdForUpdate(@Param("id") UUID id);

    /** Contenus en attente de revue de la marque depuis avant {@code cutoff}. */
    @Query("select d.id from UgcDeliverable d where d.status = com.yougc.enums.DeliverableStatus.PENDING "
            + "and d.type <> com.yougc.enums.DeliverableType.RAW and d.uploadedAt <= :cutoff")
    List<UUID> findIdsPendingSince(@Param("cutoff") Instant cutoff);
}
