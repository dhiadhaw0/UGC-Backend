package com.yougc.repository;

import com.yougc.entity.CreatorViewing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorViewingRepository extends JpaRepository<CreatorViewing, UUID> {

    Optional<CreatorViewing> findByBrandIdAndCreatorId(UUID brandId, UUID creatorId);

    List<CreatorViewing> findByBrandIdOrderByViewedAtDesc(UUID brandId);
}
