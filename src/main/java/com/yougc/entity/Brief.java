package com.yougc.entity;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CampaignSize;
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

/** Smart Brief : objectif, style, lieu, timeline, budget (+ taille S/M/L pour une campagne). */
@Entity
@Table(name = "briefs")
@SQLRestriction("deleted_at is null")
public class Brief extends BaseEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "production_type_id")
    private UUID productionTypeId;

    @Column(name = "objective")
    private String objective;

    @Column(name = "style")
    private String style;

    @Column(name = "location")
    private String location;

    @Column(name = "timeline_start")
    private LocalDate timelineStart;

    @Column(name = "timeline_end")
    private LocalDate timelineEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_tier")
    private BudgetTier budgetTier;

    @Column(name = "budget_amount", precision = 12, scale = 3)
    private BigDecimal budgetAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Enumerated(EnumType.STRING)
    @Column(name = "campaign_size")
    private CampaignSize campaignSize;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_mode")
    private BookingMode bookingMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private BriefStatus status = BriefStatus.DRAFT;

    protected Brief() {
        // JPA
    }

    public Brief(UUID brandId) {
        this.brandId = brandId;
    }

    /** Sauvegarde par étape : seuls les champs fournis (non null) sont modifiés. */
    public void mergeAnswers(UUID productionTypeId, String objective, String style, String location,
                             LocalDate timelineStart, LocalDate timelineEnd, BudgetTier budgetTier,
                             BigDecimal budgetAmount, CampaignSize campaignSize, BookingMode bookingMode) {
        if (productionTypeId != null) {
            this.productionTypeId = productionTypeId;
        }
        if (objective != null) {
            this.objective = objective;
        }
        if (style != null) {
            this.style = style;
        }
        if (location != null) {
            this.location = location;
        }
        if (timelineStart != null) {
            this.timelineStart = timelineStart;
        }
        if (timelineEnd != null) {
            this.timelineEnd = timelineEnd;
        }
        if (budgetTier != null) {
            this.budgetTier = budgetTier;
        }
        if (budgetAmount != null) {
            this.budgetAmount = budgetAmount;
        }
        if (campaignSize != null) {
            this.campaignSize = campaignSize;
        }
        if (bookingMode != null) {
            this.bookingMode = bookingMode;
        }
    }

    /** Appelé uniquement par {@code BriefStateMachine}. */
    public void applyStatus(BriefStatus status) {
        this.status = status;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getProductionTypeId() {
        return productionTypeId;
    }

    public String getObjective() {
        return objective;
    }

    public String getStyle() {
        return style;
    }

    public String getLocation() {
        return location;
    }

    public LocalDate getTimelineStart() {
        return timelineStart;
    }

    public LocalDate getTimelineEnd() {
        return timelineEnd;
    }

    public BudgetTier getBudgetTier() {
        return budgetTier;
    }

    public BigDecimal getBudgetAmount() {
        return budgetAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public CampaignSize getCampaignSize() {
        return campaignSize;
    }

    public BookingMode getBookingMode() {
        return bookingMode;
    }

    public BriefStatus getStatus() {
        return status;
    }
}
