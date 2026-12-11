package com.yougc.repository;

import com.yougc.entity.Brand;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BrandRepository extends JpaRepository<Brand, UUID> {

    Optional<Brand> findByUserId(UUID userId);

    java.util.List<Brand> findByUserIdIn(java.util.Collection<UUID> userIds);
}
