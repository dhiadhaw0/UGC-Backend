package com.yougc.entity;

import com.yougc.enums.BookingMode;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.ProductionComplexity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.SQLRestriction;

import java.util.HashSet;
import java.util.Set;

/** Type de production du catalogue (référentiel en lecture seule pour les utilisateurs). */
@Entity
@Table(name = "production_types")
@SQLRestriction("deleted_at is null")
public class ProductionType extends BaseEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private ProductionCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "complexity", nullable = false)
    private ProductionComplexity complexity;

    @Column(name = "description")
    private String description;

    @Column(name = "is_campaign", nullable = false)
    private boolean campaign;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @ElementCollection
    @CollectionTable(name = "production_type_booking_modes", joinColumns = @JoinColumn(name = "production_type_id"))
    @Column(name = "booking_mode", nullable = false)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 50)
    private Set<BookingMode> bookingModes = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "production_type_default_roles", joinColumns = @JoinColumn(name = "production_type_id"))
    @BatchSize(size = 50)
    private Set<DefaultRole> defaultRoles = new HashSet<>();

    protected ProductionType() {
        // JPA
    }

    public String getName() {
        return name;
    }

    public ProductionCategory getCategory() {
        return category;
    }

    public ProductionComplexity getComplexity() {
        return complexity;
    }

    public String getDescription() {
        return description;
    }

    public boolean isCampaign() {
        return campaign;
    }

    public boolean isActive() {
        return active;
    }

    public Set<BookingMode> getBookingModes() {
        return bookingModes;
    }

    public Set<DefaultRole> getDefaultRoles() {
        return defaultRoles;
    }
}
