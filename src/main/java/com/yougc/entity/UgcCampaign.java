package com.yougc.entity;

import com.yougc.enums.CampaignObjective;
import com.yougc.enums.CampaignStatus;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Campagne UGC d'une marque (3 à 120 créateurs). Le statut ne change que via {@code UgcCampaignStateMachine}. */
@Entity
@Table(name = "ugc_campaigns")
@SQLRestriction("deleted_at is null")
public class UgcCampaign extends VersionedEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "objective", nullable = false)
    private CampaignObjective objective;

    @Column(name = "product_type", nullable = false)
    private String productType;

    @Column(name = "product_description")
    private String productDescription;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private CampaignStatus status = CampaignStatus.SETUP;

    @Column(name = "target_reach", nullable = false)
    private long targetReach;

    @Column(name = "budget_total", nullable = false, precision = 12, scale = 3)
    private BigDecimal budgetTotal;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency = Currencies.PLATFORM;

    @Column(name = "expected_creators", nullable = false)
    private int expectedCreators;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "tone")
    private String tone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "platforms", nullable = false)
    private List<String> platforms = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_countries", nullable = false)
    private List<String> targetCountries = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "formats", nullable = false)
    private List<String> formats = new ArrayList<>();

    @Column(name = "ships_product", nullable = false)
    private boolean shipsProduct;

    @Column(name = "activated_at")
    private Instant activatedAt;

    protected UgcCampaign() {
        // JPA
    }

    public UgcCampaign(UUID brandId) {
        this.brandId = brandId;
    }

    public void define(String name, CampaignObjective objective, String productType, String productDescription,
                       long targetReach, BigDecimal budgetTotal, int expectedCreators, LocalDate startDate,
                       LocalDate endDate, String tone, List<String> platforms, List<String> targetCountries,
                       List<String> formats, boolean shipsProduct) {
        this.name = name;
        this.objective = objective;
        this.productType = productType;
        this.productDescription = productDescription;
        this.targetReach = targetReach;
        this.budgetTotal = budgetTotal;
        this.expectedCreators = expectedCreators;
        this.startDate = startDate;
        this.endDate = endDate;
        this.tone = tone;
        this.platforms = platforms;
        this.targetCountries = targetCountries;
        this.formats = formats;
        this.shipsProduct = shipsProduct;
    }

    /** Appelé uniquement par {@code UgcCampaignStateMachine}. */
    public void applyStatus(CampaignStatus status) {
        this.status = status;
    }

    public void markActivated(Instant at) {
        this.activatedAt = at;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public String getName() {
        return name;
    }

    public CampaignObjective getObjective() {
        return objective;
    }

    public String getProductType() {
        return productType;
    }

    public String getProductDescription() {
        return productDescription;
    }

    public CampaignStatus getStatus() {
        return status;
    }

    public long getTargetReach() {
        return targetReach;
    }

    public BigDecimal getBudgetTotal() {
        return budgetTotal;
    }

    public String getCurrency() {
        return currency;
    }

    public int getExpectedCreators() {
        return expectedCreators;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public String getTone() {
        return tone;
    }

    public List<String> getPlatforms() {
        return platforms;
    }

    public List<String> getTargetCountries() {
        return targetCountries;
    }

    public List<String> getFormats() {
        return formats;
    }

    public boolean isShipsProduct() {
        return shipsProduct;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }
}
