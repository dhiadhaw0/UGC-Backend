package com.yougc.entity;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BookingSource;
import com.yougc.enums.BookingStatus;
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

/** Réservation d'une équipe ou d'une proposition de campagne. Verrouillage optimiste (version). */
@Entity
@Table(name = "bookings")
@SQLRestriction("deleted_at is null")
public class Booking extends VersionedEntity {

    /** null pour une réservation directe (mission, service au forfait, devis). */
    @Column(name = "brief_id", updatable = false)
    private UUID briefId;

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "suggested_team_id", updatable = false)
    private UUID suggestedTeamId;

    @Column(name = "campaign_proposal_id", updatable = false)
    private UUID campaignProposalId;

    /** null pour une réservation directe : c'est alors {@code sourceType} qui dit d'où elle vient. */
    @Enumerated(EnumType.STRING)
    @Column(name = "booking_mode", updatable = false)
    private BookingMode bookingMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private BookingStatus status = BookingStatus.PENDING;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 3)
    private BigDecimal totalCost;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "platform_fee", nullable = false, precision = 12, scale = 3)
    private BigDecimal platformFee = BigDecimal.ZERO;

    @Column(name = "shoot_date")
    private LocalDate shootDate;

    @Column(name = "shoot_location")
    private String shootLocation;

    @Column(name = "notes")
    private String notes;

    /** Titre d'une réservation directe (le brief n'existe pas pour le porter). */
    @Column(name = "title", updatable = false)
    private String title;

    @Column(name = "delivery_days", updatable = false)
    private Integer deliveryDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, updatable = false)
    private BookingSource sourceType = BookingSource.BRIEF;

    @Column(name = "source_id", updatable = false)
    private UUID sourceId;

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

    /**
     * Réservation directe : un seul créateur, prix convenu (mission, service au forfait, devis). Pas de brief, pas
     * d'équipe suggérée. {@code sourceId} est l'id de la candidature, de la commande ou du devis d'origine : il ne
     * donne jamais deux réservations (index unique).
     */
    public static Booking direct(UUID brandId, BigDecimal totalCost, BigDecimal platformFee, String title,
                                 Integer deliveryDays, BookingSource sourceType, UUID sourceId) {
        Booking b = new Booking(null, brandId, null, null, null, totalCost, platformFee, null, null);
        b.title = title;
        b.deliveryDays = deliveryDays;
        b.sourceType = sourceType;
        b.sourceId = sourceId;
        return b;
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

    public String getTitle() {
        return title;
    }

    public Integer getDeliveryDays() {
        return deliveryDays;
    }

    public BookingSource getSourceType() {
        return sourceType;
    }

    public UUID getSourceId() {
        return sourceId;
    }
}
