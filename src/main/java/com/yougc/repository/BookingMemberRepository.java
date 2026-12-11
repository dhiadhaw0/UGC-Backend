package com.yougc.repository;

import com.yougc.entity.BookingMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingMemberRepository extends JpaRepository<BookingMember, UUID> {

    List<BookingMember> findByBookingIdOrderByCreatedAtAsc(UUID bookingId);

    List<BookingMember> findByBookingIdIn(Collection<UUID> bookingIds);

    Optional<BookingMember> findByIdAndBookingId(UUID id, UUID bookingId);

    boolean existsByBookingIdAndCreatorId(UUID bookingId, UUID creatorId);

    /** Métiers des créateurs que la marque a déjà engagés (lignes acceptées de ses réservations). */
    @Query("select distinct m.role from BookingMember m, Booking b where m.bookingId = b.id and b.brandId = :brandId "
            + "and m.inviteStatus = com.yougc.enums.MemberInviteStatus.ACCEPTED")
    List<com.yougc.enums.CreativeRole> rolesHiredBy(@Param("brandId") UUID brandId);

    /** Réservations où ce créateur a accepté sa ligne. */
    @Query("select distinct m.bookingId from BookingMember m where m.creatorId = :creatorId "
            + "and m.inviteStatus = com.yougc.enums.MemberInviteStatus.ACCEPTED")
    List<UUID> acceptedBookingIds(@Param("creatorId") UUID creatorId);

    /** Invitations restées sans réponse après leur échéance. */
    @Query("select m from BookingMember m where m.inviteStatus = com.yougc.enums.MemberInviteStatus.INVITED "
            + "and m.expiresAt is not null and m.expiresAt <= :now order by m.expiresAt asc")
    List<BookingMember> findExpiredInvites(@Param("now") Instant now);
}
