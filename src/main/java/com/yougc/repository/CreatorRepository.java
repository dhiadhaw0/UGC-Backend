package com.yougc.repository;

import com.yougc.enums.VerificationStatus;
import com.yougc.entity.Creator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CreatorRepository extends JpaRepository<Creator, UUID>, JpaSpecificationExecutor<Creator> {

    Optional<Creator> findByUserId(UUID userId);

    java.util.List<Creator> findByUserIdIn(java.util.Collection<UUID> userIds);

    @Query("select count(c) > 0 from Creator c where lower(c.username) = lower(:username)")
    boolean existsByUsernameIgnoreCase(@Param("username") String username);

    @Query("select count(c) > 0 from Creator c where lower(c.username) = lower(:username) and c.id <> :id")
    boolean existsByUsernameIgnoreCaseAndIdNot(@Param("username") String username, @Param("id") UUID id);

    Page<Creator> findByVerificationStatus(VerificationStatus status, Pageable pageable);
}
