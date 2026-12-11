package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reviews")
@SQLRestriction("deleted_at is null")
public class Review extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "reviewer_id", nullable = false, updatable = false)
    private UUID reviewerId;

    @Column(name = "reviewee_id", nullable = false, updatable = false)
    private UUID revieweeId;

    @Column(name = "rating", nullable = false, updatable = false)
    private int rating;

    @Column(name = "comment", updatable = false)
    private String comment;

    @Column(name = "reply")
    private String reply;

    @Column(name = "replied_at")
    private Instant repliedAt;

    protected Review() {
        // JPA
    }

    public Review(UUID bookingId, UUID reviewerId, UUID revieweeId, int rating, String comment) {
        this.bookingId = bookingId;
        this.reviewerId = reviewerId;
        this.revieweeId = revieweeId;
        this.rating = rating;
        this.comment = comment;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getReviewerId() {
        return reviewerId;
    }

    public UUID getRevieweeId() {
        return revieweeId;
    }

    public int getRating() {
        return rating;
    }

    public String getComment() {
        return comment;
    }

    public String getReply() {
        return reply;
    }

    public Instant getRepliedAt() {
        return repliedAt;
    }

    /** Une seule réponse, définitive : l'appelant vérifie {@code getReply() == null}. */
    public void reply(String text, Instant now) {
        this.reply = text;
        this.repliedAt = now;
    }
}
