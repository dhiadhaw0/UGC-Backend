package com.yougc.repository;

import com.yougc.entity.SupportTicket;
import com.yougc.enums.SupportCategory;
import com.yougc.enums.SupportStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, UUID> {

    @Query("select t from SupportTicket t where t.requesterId = :requester and (:status is null or t.status = :status)")
    Page<SupportTicket> findMine(@Param("requester") UUID requester, @Param("status") SupportStatus status, Pageable pageable);

    @Query("select t from SupportTicket t where (:status is null or t.status = :status) and (:category is null or t.category = :category)")
    Page<SupportTicket> findForTeam(@Param("status") SupportStatus status, @Param("category") SupportCategory category,
                                    Pageable pageable);

    long countByRequesterIdAndStatusNot(UUID requesterId, SupportStatus status);

    boolean existsByRequesterIdAndBookingIdAndCategoryAndStatusNot(UUID requesterId, UUID bookingId, SupportCategory category,
                                                                    SupportStatus status);
}
