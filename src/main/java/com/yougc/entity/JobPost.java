package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.JobStatus;
import com.yougc.enums.ProductionCategory;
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
import java.time.LocalDate;
import java.util.UUID;

/** Mission publiée par une marque : les créateurs vérifiés postulent avec un prix et un message. */
@Entity
@Table(name = "job_posts")
@SQLRestriction("deleted_at is null")
public class JobPost extends VersionedEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description", nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "required_role")
    private CreativeRole requiredRole;

    @Enumerated(EnumType.STRING)
    @Column(name = "category")
    private ProductionCategory category;

    @Column(name = "budget_min", precision = 12, scale = 3)
    private BigDecimal budgetMin;

    @Column(name = "budget_max", precision = 12, scale = 3)
    private BigDecimal budgetMax;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "location")
    private String location;

    @Column(name = "remote", nullable = false)
    private boolean remote = true;

    @Column(name = "apply_until")
    private LocalDate applyUntil;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private JobStatus status = JobStatus.OPEN;

    @Column(name = "hired_application_id")
    private UUID hiredApplicationId;

    protected JobPost() {
        // JPA
    }

    public JobPost(UUID brandId, String title, String description, CreativeRole requiredRole, ProductionCategory category,
                   BigDecimal budgetMin, BigDecimal budgetMax, String location, boolean remote, LocalDate applyUntil,
                   LocalDate dueDate) {
        this.brandId = brandId;
        edit(title, description, requiredRole, category, budgetMin, budgetMax, location, remote, applyUntil, dueDate);
    }

    /** Modification d'une mission ouverte (le service contrôle le statut). */
    public final void edit(String title, String description, CreativeRole requiredRole, ProductionCategory category,
                           BigDecimal budgetMin, BigDecimal budgetMax, String location, boolean remote,
                           LocalDate applyUntil, LocalDate dueDate) {
        this.title = title;
        this.description = description;
        this.requiredRole = requiredRole;
        this.category = category;
        this.budgetMin = budgetMin;
        this.budgetMax = budgetMax;
        this.location = location;
        this.remote = remote;
        this.applyUntil = applyUntil;
        this.dueDate = dueDate;
    }

    /** Appelé uniquement par {@code JobStateMachine}. */
    public void applyStatus(JobStatus status) {
        this.status = status;
    }

    public void markHired(UUID applicationId) {
        this.hiredApplicationId = applicationId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public CreativeRole getRequiredRole() {
        return requiredRole;
    }

    public ProductionCategory getCategory() {
        return category;
    }

    public BigDecimal getBudgetMin() {
        return budgetMin;
    }

    public BigDecimal getBudgetMax() {
        return budgetMax;
    }

    public String getCurrency() {
        return currency;
    }

    public String getLocation() {
        return location;
    }

    public boolean isRemote() {
        return remote;
    }

    public LocalDate getApplyUntil() {
        return applyUntil;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public JobStatus getStatus() {
        return status;
    }

    public UUID getHiredApplicationId() {
        return hiredApplicationId;
    }
}
