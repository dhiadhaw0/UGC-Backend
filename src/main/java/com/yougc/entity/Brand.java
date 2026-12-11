package com.yougc.entity;

import com.yougc.util.Currencies;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "brands")
public class Brand extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "company_name", nullable = false)
    private String companyName;

    @Column(name = "industry")
    private String industry;

    @Column(name = "website")
    private String website;

    @Column(name = "description")
    private String description;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "location")
    private String location;

    /** Cible d'audience : répartition géographique (ex. {"FR": 60, "BE": 40}). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_geo", columnDefinition = "jsonb")
    private Map<String, Object> targetGeo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_age", columnDefinition = "jsonb")
    private Map<String, Object> targetAge;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_gender", columnDefinition = "jsonb")
    private Map<String, Object> targetGender;

    @Column(name = "default_budget", precision = 12, scale = 3)
    private BigDecimal defaultBudget;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    protected Brand() {
        // JPA
    }

    public Brand(UUID userId, String companyName) {
        this.userId = userId;
        this.companyName = companyName;
    }

    public void update(String companyName, String industry, String website, String description, String logoUrl,
                       String location, Map<String, Object> targetGeo, Map<String, Object> targetAge,
                       Map<String, Object> targetGender, BigDecimal defaultBudget, String currency) {
        this.companyName = companyName;
        this.industry = industry;
        this.website = website;
        this.description = description;
        this.logoUrl = logoUrl;
        this.location = location;
        this.targetGeo = targetGeo;
        this.targetAge = targetAge;
        this.targetGender = targetGender;
        this.defaultBudget = defaultBudget;
        if (currency != null) {
            this.currency = currency;
        }
    }

    public UUID getUserId() {
        return userId;
    }

    public String getCompanyName() {
        return companyName;
    }

    public String getIndustry() {
        return industry;
    }

    public String getWebsite() {
        return website;
    }

    public String getDescription() {
        return description;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public String getLocation() {
        return location;
    }

    public Map<String, Object> getTargetGeo() {
        return targetGeo;
    }

    public Map<String, Object> getTargetAge() {
        return targetAge;
    }

    public Map<String, Object> getTargetGender() {
        return targetGender;
    }

    public BigDecimal getDefaultBudget() {
        return defaultBudget;
    }

    public String getCurrency() {
        return currency;
    }
}
