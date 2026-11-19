package com.yougc.repository;

import com.yougc.entity.SuggestedTeamMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SuggestedTeamMemberRepository extends JpaRepository<SuggestedTeamMember, UUID> {

    List<SuggestedTeamMember> findBySuggestedTeamIdIn(Collection<UUID> teamIds);

    List<SuggestedTeamMember> findBySuggestedTeamId(UUID teamId);

    /** Le panier BUILD est un brouillon de travail : ses lignes sont remplacées en bloc. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from SuggestedTeamMember m where m.suggestedTeamId = :teamId")
    void deleteAllByTeamId(@Param("teamId") UUID teamId);
}
