package com.yougc.repository;

import com.yougc.entity.ProductionType;
import com.yougc.enums.ProductionCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProductionTypeRepository extends JpaRepository<ProductionType, UUID> {

    List<ProductionType> findByActiveTrueOrderByCategoryAscNameAsc();

    List<ProductionType> findByActiveTrueAndCategoryOrderByNameAsc(ProductionCategory category);
}
