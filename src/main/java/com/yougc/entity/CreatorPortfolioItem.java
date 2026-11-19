package com.yougc.entity;

import com.yougc.enums.MediaType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

@Entity
@Table(name = "creator_portfolio_items")
@SQLRestriction("deleted_at is null")
public class CreatorPortfolioItem extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "media_url", nullable = false)
    private String mediaUrl;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false)
    private MediaType mediaType;

    @Column(name = "title")
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "position", nullable = false)
    private int position;

    protected CreatorPortfolioItem() {
        // JPA
    }

    public CreatorPortfolioItem(UUID creatorId, String mediaUrl, String storageKey, MediaType mediaType,
                                String title, String description, int position) {
        this.creatorId = creatorId;
        this.mediaUrl = mediaUrl;
        this.storageKey = storageKey;
        this.mediaType = mediaType;
        this.title = title;
        this.description = description;
        this.position = position;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getMediaUrl() {
        return mediaUrl;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public int getPosition() {
        return position;
    }
}
