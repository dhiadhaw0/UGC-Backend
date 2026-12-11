package com.yougc.repository;

import com.yougc.entity.ProjectMeeting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMeetingRepository extends JpaRepository<ProjectMeeting, UUID> {

    List<ProjectMeeting> findByBookingIdOrderByStartsAtAsc(UUID bookingId);

    Optional<ProjectMeeting> findByIdAndBookingId(UUID id, UUID bookingId);

    long countByBookingId(UUID bookingId);

    /** Rendez-vous prévus de ces réservations dans la fenêtre {@code [from, to)}. */
    @Query("select m from ProjectMeeting m where m.bookingId in :bookingIds and m.status = com.yougc.enums.MeetingStatus.SCHEDULED "
            + "and m.startsAt >= :from and m.startsAt < :to order by m.startsAt asc")
    List<ProjectMeeting> scheduledIn(@Param("bookingIds") Collection<UUID> bookingIds, @Param("from") Instant from,
                                     @Param("to") Instant to);

    /** À rappeler : prévus, rappel pas encore envoyé, commençant dans la fenêtre, réservation encore active. */
    @Query("select m from ProjectMeeting m, Booking b where m.bookingId = b.id and m.status = com.yougc.enums.MeetingStatus.SCHEDULED "
            + "and m.reminderSentAt is null and m.startsAt > :now and m.startsAt <= :limit "
            + "and b.status not in (com.yougc.enums.BookingStatus.CANCELLED, com.yougc.enums.BookingStatus.COMPLETED, "
            + "com.yougc.enums.BookingStatus.DISPUTED)")
    List<ProjectMeeting> dueForReminder(@Param("now") Instant now, @Param("limit") Instant limit);
}
