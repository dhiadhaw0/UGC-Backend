package com.yougc.repository;

import com.yougc.entity.ProjectFileVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectFileVersionRepository extends JpaRepository<ProjectFileVersion, UUID> {

    List<ProjectFileVersion> findByFileIdOrderByVersionNumberDesc(UUID fileId);

    List<ProjectFileVersion> findByFileIdInOrderByVersionNumberDesc(Collection<UUID> fileIds);

    Optional<ProjectFileVersion> findByIdAndFileId(UUID id, UUID fileId);

    Optional<ProjectFileVersion> findFirstByFileIdOrderByVersionNumberDesc(UUID fileId);

    long countByFileId(UUID fileId);

    boolean existsByStorageKey(String storageKey);
}
