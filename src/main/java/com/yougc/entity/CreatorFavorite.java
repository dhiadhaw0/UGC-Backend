package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

@Entity
@Table(name = "creator_favorites")
@SQLRestriction("deleted_at is null")
public class CreatorFavorite extends BaseEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    protected CreatorFavorite() {
        // JPA
    }

    public CreatorFavorite(UUID brandId, UUID creatorId) {
        this.brandId = brandId;
        this.creatorId = creatorId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }


}
