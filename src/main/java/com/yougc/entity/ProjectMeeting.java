package com.yougc.entity;

import com.yougc.enums.MeetingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Rendez-vous d'un projet. Changer l'horaire ré-arme le rappel ; un rendez-vous annulé ne bouge plus. */
@Entity
@Table(name = "project_meetings")
@SQLRestriction("deleted_at is null")
public class ProjectMeeting extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "organizer_user_id", nullable = false, updatable = false)
    private UUID organizerUserId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "meeting_url", nullable = false)
    private String meetingUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private MeetingStatus status = MeetingStatus.SCHEDULED;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    protected ProjectMeeting() {
        // JPA
    }

    public ProjectMeeting(UUID bookingId, UUID organizerUserId, String title, String description, Instant startsAt,
                          int durationMinutes, String meetingUrl) {
        this.bookingId = bookingId;
        this.organizerUserId = organizerUserId;
        this.title = title;
        this.description = description;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.meetingUrl = meetingUrl;
    }

    /** Renvoie vrai si l'horaire a changé (les invités doivent alors reconfirmer). */
    public boolean reschedule(String title, String description, Instant startsAt, int durationMinutes, String meetingUrl) {
        boolean timeChanged = !Objects.equals(this.startsAt, startsAt) || this.durationMinutes != durationMinutes;
        this.title = title;
        this.description = description;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.meetingUrl = meetingUrl;
        if (timeChanged) {
            this.reminderSentAt = null;
        }
        return timeChanged;
    }

    public void cancel() {
        this.status = MeetingStatus.CANCELLED;
    }

    public void markReminded(Instant when) {
        this.reminderSentAt = when;
    }

    public Instant endsAt() {
        return startsAt.plus(Duration.ofMinutes(durationMinutes));
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getOrganizerUserId() {
        return organizerUserId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public String getMeetingUrl() {
        return meetingUrl;
    }

    public MeetingStatus getStatus() {
        return status;
    }

    public Instant getReminderSentAt() {
        return reminderSentAt;
    }
}
