package com.yougc.entity;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BookingStatus;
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

/** Réservation d'une équipe ou d'une proposition de campagne. Verrouillage optimiste (version). */
@Entity
@Table(name = "bookings")
@SQLRestriction("deleted_at is null")
public class Booking extends VersionedEntity {

    @Column(name = "brief_id", nullable = false, updatable = false)
    private UUID briefId;

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "suggested_team_id", updatable = false)
    private UUID suggestedTeamId;

    @Column(name = "campaign_proposal_id", updatable = false)
    private UUID campaignProposalId;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_mode", nullable = false, updatable = false)
    private BookingMode bookingMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private BookingStatus status = BookingStatus.PENDING;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCost;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = "EUR";

    @Column(name = "platform_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal platformFee = BigDecimal.ZERO;

    @Column(name = "shoot_date")
    private LocalDate shootDate;

    @Column(name = "shoot_location")
    private String shootLocation;

    @Column(name = "notes")
    private String notes;

    protected Booking() {
        // JPA
    }

    public Booking(UUID briefId, UUID brandId, UUID suggestedTeamId, UUID campaignProposalId, BookingMode bookingMode,
                   BigDecimal totalCost, BigDecimal platformFee, LocalDate shootDate, String shootLocation) {
        this.briefId = briefId;
        this.brandId = brandId;
        this.suggestedTeamId = suggestedTeamId;
        this.campaignProposalId = campaignProposalId;
        this.bookingMode = bookingMode;
        this.totalCost = totalCost;
        this.platformFee = platformFee;
        this.shootDate = shootDate;
        this.shootLocation = shootLocation;
    }

    /** Appelé uniquement par {@code BookingStateMachine}. */
    public void applyStatus(BookingStatus status) {
        this.status = status;
    }

    /** Recalcul après remplacement d'un membre. */
    public void updateCost(BigDecimal totalCost, BigDecimal platformFee) {
        this.totalCost = totalCost;
        this.platformFee = platformFee;
    }

    public UUID getBriefId() {
        return briefId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getSuggestedTeamId() {
        return suggestedTeamId;
    }

    public UUID getCampaignProposalId() {
        return campaignProposalId;
    }

    public BookingMode getBookingMode() {
        return bookingMode;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public LocalDate getShootDate() {
        return shootDate;
    }

    public String getShootLocation() {
        return shootLocation;
    }

    public String getNotes() {
        return notes;
    }
}
