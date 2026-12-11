package com.yougc.repository;

import com.yougc.entity.ProjectFileComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectFileCommentRepository extends JpaRepository<ProjectFileComment, UUID> {

    /** Dans l'ordre de lecture : seconde du média, puis page, puis date (les commentaires sans position à la fin). */
    @Query("select c from ProjectFileComment c where c.versionId = :versionId "
            + "order by case when c.timecodeMs is null then 1 else 0 end, c.timecodeMs asc, "
            + "case when c.pageNumber is null then 1 else 0 end, c.pageNumber asc, c.createdAt asc")
    List<ProjectFileComment> thread(@Param("versionId") UUID versionId);

    Optional<ProjectFileComment> findByIdAndVersionId(UUID id, UUID versionId);

    long countByVersionId(UUID versionId);

    List<ProjectFileComment> findByVersionId(UUID versionId);

    /** Nombre de commentaires non résolus par version : lignes {@code [versionId, count]}. */
    @Query("select c.versionId, count(c) from ProjectFileComment c where c.versionId in :versionIds "
            + "and c.resolvedAt is null group by c.versionId")
    List<Object[]> openCounts(@Param("versionIds") Collection<UUID> versionIds);

    @Query("select c.versionId, count(c) from ProjectFileComment c where c.versionId in :versionIds group by c.versionId")
    List<Object[]> totalCounts(@Param("versionIds") Collection<UUID> versionIds);
}
