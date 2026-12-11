package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.GigStatus;
import com.yougc.enums.ProductionCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Service au forfait d'un créateur (jusqu'à trois formules : {@link GigPackage}). */
@Entity
@Table(name = "gigs")
@SQLRestriction("deleted_at is null")
public class Gig extends VersionedEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description", nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private CreativeRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "category")
    private ProductionCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private GigStatus status = GigStatus.DRAFT;

    protected Gig() {
        // JPA
    }

    public Gig(UUID creatorId, String title, String description, CreativeRole role, ProductionCategory category) {
        this.creatorId = creatorId;
        edit(title, description, role, category);
    }

    public final void edit(String title, String description, CreativeRole role, ProductionCategory category) {
        this.title = title;
        this.description = description;
        this.role = role;
        this.category = category;
    }

    /** Appelé uniquement par {@code GigStateMachine}. */
    public void applyStatus(GigStatus status) {
        this.status = status;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public CreativeRole getRole() {
        return role;
    }

    public ProductionCategory getCategory() {
        return category;
    }

    public GigStatus getStatus() {
        return status;
    }
}
