package com.yougc.entity;

import com.yougc.enums.MeetingResponse;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Un invité d'un rendez-vous et sa réponse. */
@Entity
@Table(name = "meeting_attendees")
@SQLRestriction("deleted_at is null")
public class MeetingAttendee extends BaseEntity {

    @Column(name = "meeting_id", nullable = false, updatable = false)
    private UUID meetingId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "response", nullable = false)
    private MeetingResponse response = MeetingResponse.INVITED;

    @Column(name = "responded_at")
    private Instant respondedAt;

    protected MeetingAttendee() {
        // JPA
    }

    public MeetingAttendee(UUID meetingId, UUID userId) {
        this.meetingId = meetingId;
        this.userId = userId;
    }

    public void respond(MeetingResponse response, Instant when) {
        this.response = response;
        this.respondedAt = response == MeetingResponse.INVITED ? null : when;
    }

    public UUID getMeetingId() {
        return meetingId;
    }

    public UUID getUserId() {
        return userId;
    }

    public MeetingResponse getResponse() {
        return response;
    }
}
