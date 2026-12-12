package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Message d'un ticket (jamais modifié après coup). {@code staff} = écrit par l'équipe. */
@Entity
@Table(name = "support_messages")
@SQLRestriction("deleted_at is null")
public class SupportMessage extends BaseEntity {

    @Column(name = "ticket_id", nullable = false, updatable = false)
    private UUID ticketId;

    @Column(name = "author_id", nullable = false, updatable = false)
    private UUID authorId;

    @Column(name = "staff", nullable = false, updatable = false)
    private boolean staff;

    @Column(name = "body", nullable = false, updatable = false)
    private String body;

    protected SupportMessage() {
        // JPA
    }

    public SupportMessage(UUID ticketId, UUID authorId, boolean staff, String body) {
        this.ticketId = ticketId;
        this.authorId = authorId;
        this.staff = staff;
        this.body = body;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public UUID getAuthorId() {
        return authorId;
    }

    public boolean isStaff() {
        return staff;
    }

    public String getBody() {
        return body;
    }
}
