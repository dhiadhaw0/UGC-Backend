package com.yougc.repository;

import com.yougc.entity.ProjectMilestone;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMilestoneRepository extends JpaRepository<ProjectMilestone, UUID> {

    Optional<ProjectMilestone> findByIdAndBookingId(UUID id, UUID bookingId);

    long countByBookingId(UUID bookingId);

    /** Jalons d'une réservation : par échéance (sans échéance en dernier), puis par ancienneté. */
    @Query("select m from ProjectMilestone m where m.bookingId = :bookingId "
            + "order by case when m.dueDate is null then 1 else 0 end, m.dueDate asc, m.createdAt asc")
    List<ProjectMilestone> board(@Param("bookingId") UUID bookingId);

    /** Jalons de ces réservations dont l'échéance tombe dans {@code [from, to)} (calendrier). */
    @Query("select m from ProjectMilestone m where m.bookingId in :bookingIds and m.dueDate >= :from and m.dueDate < :to "
            + "order by m.dueDate asc, m.createdAt asc")
    List<ProjectMilestone> dueBetween(@Param("bookingIds") java.util.Collection<UUID> bookingIds,
                                      @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** À rappeler : pas approuvés, échéance atteinte ou dépassée, rappel pas encore envoyé, réservation encore active. */
    @Query("select m from ProjectMilestone m, Booking b where m.bookingId = b.id and m.reminderSentAt is null "
            + "and m.status <> com.yougc.enums.MilestoneStatus.APPROVED and m.dueDate is not null and m.dueDate <= :limit "
            + "and b.status not in (com.yougc.enums.BookingStatus.CANCELLED, com.yougc.enums.BookingStatus.COMPLETED, "
            + "com.yougc.enums.BookingStatus.DISPUTED)")
    List<ProjectMilestone> dueForReminder(@Param("limit") LocalDate limit);
}
