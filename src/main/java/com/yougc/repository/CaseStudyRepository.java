package com.yougc.repository;

import com.yougc.entity.CreatorCaseStudy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CaseStudyRepository extends JpaRepository<CreatorCaseStudy, UUID> {

    List<CreatorCaseStudy> findByCreatorIdOrderByPositionAscCreatedAtAsc(UUID creatorId);

    Optional<CreatorCaseStudy> findByIdAndCreatorId(UUID id, UUID creatorId);

    long countByCreatorId(UUID creatorId);
}
