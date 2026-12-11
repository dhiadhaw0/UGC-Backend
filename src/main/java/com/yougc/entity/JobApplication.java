package com.yougc.entity;

import com.yougc.enums.ApplicationStatus;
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

/** Candidature d'un créateur à une mission : son prix, son délai et son message. */
@Entity
@Table(name = "job_applications")
@SQLRestriction("deleted_at is null")
public class JobApplication extends VersionedEntity {

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "price", nullable = false, precision = 12, scale = 3)
    private BigDecimal price;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "delivery_days", nullable = false)
    private int deliveryDays;

    @Column(name = "message", nullable = false)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ApplicationStatus status = ApplicationStatus.SUBMITTED;

    @Column(name = "booking_id")
    private UUID bookingId;

    protected JobApplication() {
        // JPA
    }

    public JobApplication(UUID jobId, UUID creatorId, BigDecimal price, int deliveryDays, String message) {
        this.jobId = jobId;
        this.creatorId = creatorId;
        revise(price, deliveryDays, message);
    }

    /** Nouvelle candidature après un retrait, ou mise à jour d'une candidature encore ouverte. */
    public final void revise(BigDecimal price, int deliveryDays, String message) {
        this.price = price;
        this.deliveryDays = deliveryDays;
        this.message = message;
    }

    /** Appelé uniquement par {@code ApplicationStateMachine}. */
    public void applyStatus(ApplicationStatus status) {
        this.status = status;
    }

    public void linkBooking(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public UUID getCreatorId() {
        return creatorId;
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

    public String getMessage() {
        return message;
    }

    public ApplicationStatus getStatus() {
        return status;
    }

    public UUID getBookingId() {
        return bookingId;
    }
}
