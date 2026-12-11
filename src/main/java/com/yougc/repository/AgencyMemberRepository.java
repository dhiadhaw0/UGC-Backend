package com.yougc.repository;

import com.yougc.entity.AgencyMember;
import com.yougc.enums.AgencyMemberStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgencyMemberRepository extends JpaRepository<AgencyMember, UUID> {

    List<AgencyMember> findByAgencyIdAndStatusInOrderByCreatedAtAsc(UUID agencyId, Collection<AgencyMemberStatus> statuses);

    Optional<AgencyMember> findByCreatorIdAndStatus(UUID creatorId, AgencyMemberStatus status);

    Optional<AgencyMember> findByAgencyIdAndCreatorIdAndStatusIn(UUID agencyId, UUID creatorId, Collection<AgencyMemberStatus> statuses);

    List<AgencyMember> findByCreatorIdAndStatusOrderByCreatedAtDesc(UUID creatorId, AgencyMemberStatus status);
}
