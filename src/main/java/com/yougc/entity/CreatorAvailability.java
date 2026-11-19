package com.yougc.entity;

import com.yougc.enums.AvailabilityKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/** Créneau de disponibilité ou période d'indisponibilité d'un créateur. */
@Entity
@Table(name = "creator_availability")
public class CreatorAvailability extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private AvailabilityKind kind;

    protected CreatorAvailability() {
        // JPA
    }

    public CreatorAvailability(UUID creatorId, LocalDate startDate, LocalDate endDate, AvailabilityKind kind) {
        this.creatorId = creatorId;
        this.startDate = startDate;
        this.endDate = endDate;
        this.kind = kind;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public AvailabilityKind getKind() {
        return kind;
    }
}
