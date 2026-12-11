package com.yougc.repository;

import com.yougc.entity.BookingMember;
import com.yougc.enums.BookingStatus;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

/** Chiffres de fiabilité d'un créateur, lus dans les réservations (jamais saisis). */
public interface CreatorStatsRepository extends Repository<BookingMember, UUID> {

    /** Réservations dans l'état {@code status} où le créateur a accepté sa ligne. */
    @Query("select count(distinct b.id) from Booking b, BookingMember m where m.bookingId = b.id "
            + "and m.creatorId = :creatorId and m.inviteStatus = com.yougc.enums.MemberInviteStatus.ACCEPTED "
            + "and b.status = :status")
    long countEngagements(@Param("creatorId") UUID creatorId, @Param("status") BookingStatus status);

    /** Invitations auxquelles le créateur a répondu (accepté ou refusé ; une invitation expirée n'est pas une réponse). */
    @Query("select count(m) from BookingMember m where m.creatorId = :creatorId and m.respondedAt is not null "
            + "and m.inviteStatus in (com.yougc.enums.MemberInviteStatus.ACCEPTED, com.yougc.enums.MemberInviteStatus.DECLINED)")
    long countResponded(@Param("creatorId") UUID creatorId);

    /** Délai moyen de réponse, en secondes (null si aucune réponse). */
    @Query(value = "select avg(extract(epoch from (responded_at - created_at))) from booking_members "
            + "where creator_id = :creatorId and deleted_at is null and responded_at is not null "
            + "and invite_status in ('ACCEPTED', 'DECLINED')", nativeQuery = true)
    Double averageResponseSeconds(@Param("creatorId") UUID creatorId);
}
