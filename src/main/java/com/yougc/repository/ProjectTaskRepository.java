package com.yougc.repository;

import com.yougc.entity.ProjectTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectTaskRepository extends JpaRepository<ProjectTask, UUID> {

    Optional<ProjectTask> findByIdAndBookingId(UUID id, UUID bookingId);

    long countByBookingId(UUID bookingId);

    @Query("select t from ProjectTask t where t.bookingId = :bookingId "
            + "order by case when t.dueDate is null then 1 else 0 end, t.dueDate asc, t.createdAt asc")
    List<ProjectTask> board(@Param("bookingId") UUID bookingId);

    /** Les tâches d'un jalon supprimé restent, détachées du jalon. */
    List<ProjectTask> findByMilestoneId(UUID milestoneId);

    /** Tâches de ces réservations dont l'échéance tombe dans {@code [from, to)} (calendrier). */
    @Query("select t from ProjectTask t where t.bookingId in :bookingIds and t.dueDate >= :from and t.dueDate < :to "
            + "order by t.dueDate asc, t.createdAt asc")
    List<ProjectTask> dueBetween(@Param("bookingIds") java.util.Collection<UUID> bookingIds,
                                 @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select t from ProjectTask t, Booking b where t.bookingId = b.id and t.reminderSentAt is null "
            + "and t.status <> com.yougc.enums.ProjectTaskStatus.DONE and t.dueDate is not null and t.dueDate <= :limit "
            + "and b.status not in (com.yougc.enums.BookingStatus.CANCELLED, com.yougc.enums.BookingStatus.COMPLETED, "
            + "com.yougc.enums.BookingStatus.DISPUTED)")
    List<ProjectTask> dueForReminder(@Param("limit") LocalDate limit);
}
