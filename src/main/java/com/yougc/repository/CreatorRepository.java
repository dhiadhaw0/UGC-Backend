package com.yougc.repository;

import com.yougc.enums.VerificationStatus;
import com.yougc.entity.Creator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CreatorRepository extends JpaRepository<Creator, UUID>, JpaSpecificationExecutor<Creator> {

    Optional<Creator> findByUserId(UUID userId);

    java.util.List<Creator> findByUserIdIn(java.util.Collection<UUID> userIds);

    @Query("select count(c) > 0 from Creator c where lower(c.username) = lower(:username)")
    boolean existsByUsernameIgnoreCase(@Param("username") String username);

    @Query("select count(c) > 0 from Creator c where lower(c.username) = lower(:username) and c.id <> :id")
    boolean existsByUsernameIgnoreCaseAndIdNot(@Param("username") String username, @Param("id") UUID id);

    Page<Creator> findByVerificationStatus(VerificationStatus status, Pageable pageable);

    /** Créateurs vérifiés, disponibles, du métier demandé, hors {@code excluded} ; les mieux notés d'abord. */
    @Query("select c from Creator c where c.verificationStatus = com.yougc.enums.VerificationStatus.VERIFIED "
            + "and c.deletedAt is null and c.available = true and c.primaryRole in :roles and c.id not in :excluded "
            + "order by c.ratingAvg desc, c.ratingCount desc, c.id asc")
    java.util.List<Creator> recommendedForRoles(@Param("roles") java.util.Collection<com.yougc.enums.CreativeRole> roles,
                                                @Param("excluded") java.util.Collection<UUID> excluded, Pageable pageable);

    /** Repli sans historique : les créateurs vérifiés et disponibles les mieux notés. */
    @Query("select c from Creator c where c.verificationStatus = com.yougc.enums.VerificationStatus.VERIFIED "
            + "and c.deletedAt is null and c.available = true and c.id not in :excluded "
            + "order by c.ratingAvg desc, c.ratingCount desc, c.id asc")
    java.util.List<Creator> topRated(@Param("excluded") java.util.Collection<UUID> excluded, Pageable pageable);
}
