package com.yougc.repository;

import com.yougc.entity.UgcCreatorProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UgcCreatorProfileRepository extends JpaRepository<UgcCreatorProfile, UUID> {

    Optional<UgcCreatorProfile> findByCreatorId(UUID creatorId);

    List<UgcCreatorProfile> findByCreatorIdIn(Collection<UUID> creatorIds);

    /**
     * Profils des créateurs vérifiés, disponibles, de rôle UGC (principal ou secondaire) et qui acceptent les missions
     * payées. Les autres filtres (compte de paiement, calendrier, budget) sont appliqués par ShortlistService.
     */
    @Query("select p from UgcCreatorProfile p, Creator c where p.creatorId = c.id "
            + "and c.verificationStatus = com.yougc.enums.VerificationStatus.VERIFIED and c.available = true "
            + "and p.acceptsPaid = true and c.deletedAt is null")
    List<UgcCreatorProfile> findEligible();

    /** Moyennes du vivier de créateurs (pour estimer le coût et le reach d'une campagne). */
    @Query("select avg(p.pricePerVideo), avg(p.avgViews) from UgcCreatorProfile p, Creator c where p.creatorId = c.id "
            + "and c.verificationStatus = com.yougc.enums.VerificationStatus.VERIFIED and c.available = true "
            + "and p.acceptsPaid = true and p.pricePerVideo > 0 and c.deletedAt is null")
    List<Object[]> poolAverages();
}
