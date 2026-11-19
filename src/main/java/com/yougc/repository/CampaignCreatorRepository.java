package com.yougc.repository;

import com.yougc.entity.CampaignCreator;
import com.yougc.enums.CreatorCampaignStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignCreatorRepository extends JpaRepository<CampaignCreator, UUID> {

    List<CampaignCreator> findByCampaignIdOrderByCreatedAtAsc(UUID campaignId);

    List<CampaignCreator> findByCampaignIdAndStatusIn(UUID campaignId, Collection<CreatorCampaignStatus> statuses);

    Page<CampaignCreator> findByCampaignId(UUID campaignId, Pageable pageable);

    Page<CampaignCreator> findByCampaignIdAndStatus(UUID campaignId, CreatorCampaignStatus status, Pageable pageable);

    List<CampaignCreator> findAllByCreatorId(UUID creatorId);

    Page<CampaignCreator> findByCreatorId(UUID creatorId, Pageable pageable);

    Page<CampaignCreator> findByCreatorIdAndStatus(UUID creatorId, CreatorCampaignStatus status, Pageable pageable);

    boolean existsByCampaignIdAndCreatorId(UUID campaignId, UUID creatorId);

    Optional<CampaignCreator> findByCampaignIdAndCreatorId(UUID campaignId, UUID creatorId);

    /** Verrou pessimiste : une acceptation, un remplacement et une expiration ne peuvent pas se croiser. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CampaignCreator c where c.id = :id")
    Optional<CampaignCreator> findByIdForUpdate(@Param("id") UUID id);

    /** Offres mises en file et pas encore envoyées, les plus anciennes d'abord. */
    @Query("select c.id from CampaignCreator c where c.offeredAt is null and c.offerQueuedAt is not null "
            + "and c.status = com.yougc.enums.CreatorCampaignStatus.PENDING order by c.offerQueuedAt, c.id")
    List<UUID> findQueuedOfferIds(Pageable pageable);

    /** Nombre d'offres envoyées depuis cet instant (cadence d'envoi en masse). */
    @Query("select count(c) from CampaignCreator c where c.offeredAt > :since")
    long countOffersSentSince(@Param("since") Instant since);

    /** Offres envoyées sans réponse après l'échéance. */
    @Query("select c.id from CampaignCreator c where c.status = com.yougc.enums.CreatorCampaignStatus.PENDING "
            + "and c.offeredAt is not null and c.offerExpiresAt <= :now")
    List<UUID> findExpiredOfferIds(@Param("now") Instant now);

    /** Somme des prix des créateurs qui comptent dans le budget (hors refus et remplacés). */
    @Query("select coalesce(sum(c.price), 0) from CampaignCreator c where c.campaignId = :campaignId "
            + "and c.status in (com.yougc.enums.CreatorCampaignStatus.PENDING, com.yougc.enums.CreatorCampaignStatus.ACCEPTED, "
            + "com.yougc.enums.CreatorCampaignStatus.DELIVERED, com.yougc.enums.CreatorCampaignStatus.PAID)")
    BigDecimal committedAmount(@Param("campaignId") UUID campaignId);

    /** Créateurs qui doivent encore livrer (rappels d'échéance). */
    @Query("select c.id from CampaignCreator c where c.status = com.yougc.enums.CreatorCampaignStatus.ACCEPTED "
            + "and c.deliveryDeadline is not null")
    List<UUID> findIdsAwaitingDelivery();

    long countByCampaignIdAndStatus(UUID campaignId, CreatorCampaignStatus status);
}
