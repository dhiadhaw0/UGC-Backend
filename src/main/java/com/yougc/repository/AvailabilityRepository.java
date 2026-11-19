package com.yougc.repository;

import com.yougc.entity.CreatorAvailability;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AvailabilityRepository extends JpaRepository<CreatorAvailability, UUID> {

    List<CreatorAvailability> findByCreatorIdOrderByStartDateAsc(UUID creatorId);

    /** Le créateur a-t-il une période BLOCKED qui chevauche [from, to] ? */
    @Query("select count(a) > 0 from CreatorAvailability a where a.creatorId = :creatorId "
            + "and a.kind = com.yougc.enums.AvailabilityKind.BLOCKED and a.startDate <= :to and a.endDate >= :from")
    boolean isBlocked(@Param("creatorId") UUID creatorId, @Param("from") java.time.LocalDate from,
                      @Param("to") java.time.LocalDate to);

    /** Parmi ces créateurs, ceux qui ont une période BLOCKED qui chevauche [from, to] (une seule requête). */
    @Query("select distinct a.creatorId from CreatorAvailability a where a.creatorId in :creatorIds "
            + "and a.kind = com.yougc.enums.AvailabilityKind.BLOCKED and a.startDate <= :to and a.endDate >= :from")
    List<UUID> findBlockedCreatorIds(@Param("creatorIds") java.util.Collection<UUID> creatorIds,
                                     @Param("from") java.time.LocalDate from, @Param("to") java.time.LocalDate to);

    /** Le calendrier est une donnée opérationnelle remplacée en bloc (pas une donnée métier à conserver). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from CreatorAvailability a where a.creatorId = :creatorId")
    void deleteAllByCreatorId(@Param("creatorId") UUID creatorId);
}
