package com.yougc.entity;

import com.yougc.enums.ProjectTaskStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** Tâche d'une réservation, éventuellement rattachée à un jalon et assignée à un créateur accepté. */
@Entity
@Table(name = "project_tasks")
@SQLRestriction("deleted_at is null")
public class ProjectTask extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "milestone_id")
    private UUID milestoneId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "assignee_creator_id")
    private UUID assigneeCreatorId;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ProjectTaskStatus status = ProjectTaskStatus.TODO;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected ProjectTask() {
        // JPA
    }

    public ProjectTask(UUID bookingId, UUID createdBy) {
        this.bookingId = bookingId;
        this.createdBy = createdBy;
    }

    public void edit(UUID milestoneId, String title, String description, UUID assigneeCreatorId, LocalDate dueDate) {
        this.milestoneId = milestoneId;
        this.title = title;
        this.description = description;
        if (!Objects.equals(this.dueDate, dueDate) || !Objects.equals(this.assigneeCreatorId, assigneeCreatorId)) {
            this.reminderSentAt = null; // nouvelle échéance ou nouveau responsable : nouveau rappel
        }
        this.assigneeCreatorId = assigneeCreatorId;
        this.dueDate = dueDate;
    }

    public void applyStatus(ProjectTaskStatus status) {
        this.status = status;
    }

    public void markReminded(Instant when) {
        this.reminderSentAt = when;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getMilestoneId() {
        return milestoneId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public UUID getAssigneeCreatorId() {
        return assigneeCreatorId;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public ProjectTaskStatus getStatus() {
        return status;
    }

    public Instant getReminderSentAt() {
        return reminderSentAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
