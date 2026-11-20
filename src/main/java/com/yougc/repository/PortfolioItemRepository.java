package com.yougc.repository;

import com.yougc.entity.CreatorPortfolioItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PortfolioItemRepository extends JpaRepository<CreatorPortfolioItem, UUID> {

    List<CreatorPortfolioItem> findByCreatorIdOrderByPositionAscCreatedAtAsc(UUID creatorId);

    Optional<CreatorPortfolioItem> findByIdAndCreatorId(UUID id, UUID creatorId);

    Optional<CreatorPortfolioItem> findByStorageKey(String storageKey);

    boolean existsByCreatorIdAndStorageKey(UUID creatorId, String storageKey);

    long countByCreatorId(UUID creatorId);

    @Query("select coalesce(max(i.position), -1) from CreatorPortfolioItem i where i.creatorId = :creatorId")
    int maxPosition(@Param("creatorId") UUID creatorId);
}
