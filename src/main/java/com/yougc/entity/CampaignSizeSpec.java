package com.yougc.entity;

import com.yougc.enums.CampaignSize;
import com.yougc.util.Currencies;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

/** Taille de campagne S / M / L : fourchette de budget, volumes de livrables et rôles prédéfinis (table campaign_sizes). */
@Entity
@Table(name = "campaign_sizes")
@SQLRestriction("deleted_at is null")
public class CampaignSizeSpec extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "size", nullable = false)
    private CampaignSize size;

    @Column(name = "min_budget", nullable = false, precision = 12, scale = 3)
    private BigDecimal minBudget;

    @Column(name = "max_budget", nullable = false, precision = 12, scale = 3)
    private BigDecimal maxBudget;

    @Column(name = "min_photos", nullable = false)
    private int minPhotos;

    @Column(name = "max_photos", nullable = false)
    private int maxPhotos;

    @Column(name = "min_videos", nullable = false)
    private int minVideos;

    @Column(name = "max_videos", nullable = false)
    private int maxVideos;

    @Column(name = "description")
    private String description;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @ElementCollection
    @CollectionTable(name = "campaign_size_roles", joinColumns = @JoinColumn(name = "campaign_size_id"))
    @BatchSize(size = 10)
    private Set<SizeRole> roles = new HashSet<>();

    protected CampaignSizeSpec() {
        // JPA
    }

    public CampaignSize getSize() {
        return size;
    }

    public BigDecimal getMinBudget() {
        return minBudget;
    }

    public BigDecimal getMaxBudget() {
        return maxBudget;
    }

    public int getMinPhotos() {
        return minPhotos;
    }

    public int getMaxPhotos() {
        return maxPhotos;
    }

    public int getMinVideos() {
        return minVideos;
    }

    public int getMaxVideos() {
        return maxVideos;
    }

    public String getDescription() {
        return description;
    }

    public String getCurrency() {
        return currency;
    }

    public Set<SizeRole> getRoles() {
        return roles;
    }
}
