package com.yougc.repository;

import com.yougc.entity.StoredFile;
import com.yougc.enums.FileScanStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoredFileRepository extends JpaRepository<StoredFile, UUID> {

    List<StoredFile> findByStorageKeyIn(Collection<String> storageKeys);

    Optional<StoredFile> findByStorageKey(String storageKey);

    /** File d'analyse : les plus anciens d'abord. */
    List<StoredFile> findByScanStatusOrderByCreatedAtAsc(FileScanStatus status, Pageable page);

    Page<StoredFile> findByScanStatus(FileScanStatus status, Pageable page);

    long countByScanStatus(FileScanStatus status);
}
