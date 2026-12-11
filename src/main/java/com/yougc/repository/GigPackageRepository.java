package com.yougc.repository;

import com.yougc.entity.GigPackage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GigPackageRepository extends JpaRepository<GigPackage, UUID> {

    List<GigPackage> findByGigIdOrderByPriceAsc(UUID gigId);

    List<GigPackage> findByGigIdIn(Collection<UUID> gigIds);

    Optional<GigPackage> findByIdAndGigId(UUID id, UUID gigId);
}
