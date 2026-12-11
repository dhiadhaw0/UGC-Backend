package com.yougc.repository;

import com.yougc.entity.CreatorList;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorListRepository extends JpaRepository<CreatorList, UUID> {

    List<CreatorList> findByBrandIdOrderByNameAsc(UUID brandId);

    Optional<CreatorList> findByIdAndBrandId(UUID id, UUID brandId);

    boolean existsByBrandIdAndNameIgnoreCase(UUID brandId, String name);

    boolean existsByBrandIdAndNameIgnoreCaseAndIdNot(UUID brandId, String name, UUID id);

    long countByBrandId(UUID brandId);
}
