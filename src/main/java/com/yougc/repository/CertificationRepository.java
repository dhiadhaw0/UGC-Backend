package com.yougc.repository;

import com.yougc.entity.CreatorCertification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CertificationRepository extends JpaRepository<CreatorCertification, UUID> {

    List<CreatorCertification> findByCreatorIdOrderByYearDescCreatedAtAsc(UUID creatorId);

    Optional<CreatorCertification> findByIdAndCreatorId(UUID id, UUID creatorId);

    long countByCreatorId(UUID creatorId);
}
