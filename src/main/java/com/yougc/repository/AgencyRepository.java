package com.yougc.repository;

import com.yougc.entity.Agency;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AgencyRepository extends JpaRepository<Agency, UUID> {

    Optional<Agency> findByOwnerCreatorId(UUID ownerCreatorId);

    /** Verrou : toute modification des membres ou des parts d'une agence est sérialisée. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Agency a where a.id = :id")
    Optional<Agency> findByIdForUpdate(@Param("id") UUID id);
}
