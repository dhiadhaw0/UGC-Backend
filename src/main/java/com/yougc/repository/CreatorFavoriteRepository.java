package com.yougc.repository;

import com.yougc.entity.CreatorFavorite;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorFavoriteRepository extends JpaRepository<CreatorFavorite, UUID> {

    Optional<CreatorFavorite> findByBrandIdAndCreatorId(UUID brandId, UUID creatorId);

    Page<CreatorFavorite> findByBrandId(UUID brandId, Pageable pageable);

    List<CreatorFavorite> findTop1000ByBrandId(UUID brandId);

    long countByBrandId(UUID brandId);
}
