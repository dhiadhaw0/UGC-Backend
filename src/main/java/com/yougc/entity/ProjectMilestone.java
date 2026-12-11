package com.yougc.entity;

import com.yougc.enums.MilestoneStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Jalon d'une réservation. Les transitions d'état passent par {@code ProjectService}. */
@Entity
@Table(name = "project_milestones")
@SQLRestriction("deleted_at is null")
public class ProjectMilestone extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private MilestoneStatus status = MilestoneStatus.PLANNED;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected ProjectMilestone() {
        // JPA
    }

    public ProjectMilestone(UUID bookingId, String title, String description, LocalDate dueDate, UUID createdBy) {
        this.bookingId = bookingId;
        this.title = title;
        this.description = description;
        this.dueDate = dueDate;
        this.createdBy = createdBy;
    }

    public void edit(String title, String description, LocalDate dueDate) {
        this.title = title;
        this.description = description;
        if (!java.util.Objects.equals(this.dueDate, dueDate)) {
            this.reminderSentAt = null; // nouvelle échéance : nouveau rappel
        }
        this.dueDate = dueDate;
    }

    public void applyStatus(MilestoneStatus status) {
        this.status = status;
    }

    public void markReminded(Instant when) {
        this.reminderSentAt = when;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public MilestoneStatus getStatus() {
        return status;
    }

    public Instant getReminderSentAt() {
        return reminderSentAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
