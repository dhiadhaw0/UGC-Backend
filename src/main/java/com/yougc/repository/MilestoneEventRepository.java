package com.yougc.repository;

import com.yougc.entity.MilestoneEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MilestoneEventRepository extends JpaRepository<MilestoneEvent, UUID> {

    List<MilestoneEvent> findByMilestoneIdOrderByCreatedAtAscIdAsc(UUID milestoneId);

    long countByMilestoneId(UUID milestoneId);
}
