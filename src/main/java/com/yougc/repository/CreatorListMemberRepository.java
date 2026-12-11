package com.yougc.repository;

import com.yougc.entity.CreatorListMember;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorListMemberRepository extends JpaRepository<CreatorListMember, UUID> {

    Optional<CreatorListMember> findByListIdAndCreatorId(UUID listId, UUID creatorId);

    Page<CreatorListMember> findByListId(UUID listId, Pageable pageable);

    List<CreatorListMember> findByListId(UUID listId);

    long countByListId(UUID listId);

    /** Nombre de membres de chaque liste : lignes {@code [listId, count]}. */
    @Query("select m.listId, count(m) from CreatorListMember m where m.listId in :listIds group by m.listId")
    List<Object[]> countByLists(@Param("listIds") Collection<UUID> listIds);
}
