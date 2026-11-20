package com.yougc.repository;

import com.yougc.entity.ContentReport;
import com.yougc.enums.ReportStatus;
import com.yougc.enums.ReportTargetType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ContentReportRepository extends JpaRepository<ContentReport, UUID> {

    boolean existsByReporterIdAndTargetTypeAndTargetIdAndStatus(UUID reporterId, ReportTargetType type, UUID targetId, ReportStatus status);

    List<ContentReport> findByTargetTypeAndTargetIdAndStatus(ReportTargetType type, UUID targetId, ReportStatus status);

    Page<ContentReport> findByStatus(ReportStatus status, Pageable pageable);

    List<ContentReport> findByReporterIdOrderByCreatedAtAsc(UUID reporterId);

    long countByStatus(ReportStatus status);
}
