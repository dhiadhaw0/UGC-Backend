package com.yougc.repository;

import com.yougc.entity.ProjectFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectFileRepository extends JpaRepository<ProjectFile, UUID> {

    List<ProjectFile> findByBookingIdOrderByCreatedAtDesc(UUID bookingId);

    Optional<ProjectFile> findByIdAndBookingId(UUID id, UUID bookingId);

    long countByBookingId(UUID bookingId);

    boolean existsByBookingIdAndNameIgnoreCase(UUID bookingId, String name);
}
