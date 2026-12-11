package com.yougc.repository;

import com.yougc.entity.Booking;
import com.yougc.enums.BookingStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    /** Verrou pessimiste : sérialise les réponses simultanées des membres et les changements de statut. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") UUID id);

    Page<Booking> findByStatus(BookingStatus status, Pageable pageable);

    Optional<Booking> findBySuggestedTeamId(UUID suggestedTeamId);

    Optional<Booking> findByCampaignProposalId(UUID campaignProposalId);

    Optional<Booking> findBySourceTypeAndSourceId(com.yougc.enums.BookingSource sourceType, UUID sourceId);

    Page<Booking> findByBrandId(UUID brandId, Pageable pageable);

    Page<Booking> findByBrandIdAndStatus(UUID brandId, BookingStatus status, Pageable pageable);

    long countByBrandIdAndStatus(UUID brandId, BookingStatus status);

    @Query("select b from Booking b where b.id in (select m.bookingId from BookingMember m where m.creatorId = :creatorId)")
    Page<Booking> findForCreator(@Param("creatorId") UUID creatorId, Pageable pageable);

    @Query("select b from Booking b where b.status = :status and b.id in "
            + "(select m.bookingId from BookingMember m where m.creatorId = :creatorId)")
    Page<Booking> findForCreatorAndStatus(@Param("creatorId") UUID creatorId, @Param("status") BookingStatus status,
                                          Pageable pageable);

    /** Bookings confirmés dont la date de tournage est atteinte (passage automatique en IN_PROGRESS). */
    @Query("select b from Booking b where b.status = com.yougc.enums.BookingStatus.CONFIRMED "
            + "and b.shootDate is not null and b.shootDate <= :today")
    List<Booking> findConfirmedDueToStart(@Param("today") LocalDate today);
}
