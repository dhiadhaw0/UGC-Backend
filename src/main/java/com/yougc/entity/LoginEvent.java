package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** Journal des connexions (succès et échecs). */
@Entity
@Table(name = "login_events")
public class LoginEvent extends BaseEntity {

    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "email", nullable = false, updatable = false)
    private String email;

    @Column(name = "success", nullable = false, updatable = false)
    private boolean success;

    @Column(name = "reason", updatable = false)
    private String reason;

    @Column(name = "ip", updatable = false)
    private String ip;

    @Column(name = "user_agent", updatable = false)
    private String userAgent;

    protected LoginEvent() {
        // JPA
    }

    public LoginEvent(UUID userId, String email, boolean success, String reason, String ip, String userAgent) {
        this.userId = userId;
        this.email = email;
        this.success = success;
        this.reason = reason;
        this.ip = ip;
        this.userAgent = userAgent;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getEmail() {
        return email;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getReason() {
        return reason;
    }
}
