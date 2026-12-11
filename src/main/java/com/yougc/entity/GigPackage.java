package com.yougc.entity;

import com.yougc.enums.GigPackageTier;
import com.yougc.util.Currencies;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

/** Une formule d'un service au forfait : prix, délai et nombre de révisions annoncés. */
@Entity
@Table(name = "gig_packages")
@SQLRestriction("deleted_at is null")
public class GigPackage extends BaseEntity {

    @Column(name = "gig_id", nullable = false, updatable = false)
    private UUID gigId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, updatable = false)
    private GigPackageTier tier;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "price", nullable = false, precision = 12, scale = 3)
    private BigDecimal price;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "delivery_days", nullable = false)
    private int deliveryDays;

    @Column(name = "revisions", nullable = false)
    private int revisions;

    protected GigPackage() {
        // JPA
    }

    public GigPackage(UUID gigId, GigPackageTier tier, String name, String description, BigDecimal price,
                      int deliveryDays, int revisions) {
        this.gigId = gigId;
        this.tier = tier;
        edit(name, description, price, deliveryDays, revisions);
    }

    public final void edit(String name, String description, BigDecimal price, int deliveryDays, int revisions) {
        this.name = name;
        this.description = description;
        this.price = price;
        this.deliveryDays = deliveryDays;
        this.revisions = revisions;
    }

    public UUID getGigId() {
        return gigId;
    }

    public GigPackageTier getTier() {
        return tier;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public int getDeliveryDays() {
        return deliveryDays;
    }

    public int getRevisions() {
        return revisions;
    }
}
