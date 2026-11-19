package com.yougc.repository;

import com.yougc.entity.RateRange;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RateRangeRepository extends JpaRepository<RateRange, UUID> {

    Optional<RateRange> findByRoleAndBudgetTier(CreativeRole role, BudgetTier budgetTier);

    List<RateRange> findByBudgetTier(BudgetTier budgetTier);

    List<RateRange> findByRole(CreativeRole role);

    List<RateRange> findAllByOrderByRoleAscMinRateAsc();
}
