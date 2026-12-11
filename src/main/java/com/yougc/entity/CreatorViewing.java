package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "creator_viewings")
@SQLRestriction("deleted_at is null")
public class CreatorViewing extends BaseEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "viewed_at", nullable = false)
    private Instant viewedAt;

    protected CreatorViewing() {
        // JPA
    }

    public CreatorViewing(UUID brandId, UUID creatorId, Instant viewedAt) {
        this.brandId = brandId;
        this.creatorId = creatorId;
        this.viewedAt = viewedAt;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public Instant getViewedAt() {
        return viewedAt;
    }

    public void seenAt(Instant when) {
        this.viewedAt = when;
    }

}
