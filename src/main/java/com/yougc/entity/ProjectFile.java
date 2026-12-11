package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Fichier partagé d'un projet : un nom, plusieurs versions ({@link ProjectFileVersion}). */
@Entity
@Table(name = "project_files")
@SQLRestriction("deleted_at is null")
public class ProjectFile extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected ProjectFile() {
        // JPA
    }

    public ProjectFile(UUID bookingId, String name, UUID createdBy) {
        this.bookingId = bookingId;
        this.name = name;
        this.createdBy = createdBy;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public String getName() {
        return name;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
