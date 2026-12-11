package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "suggested_team_members")
@SQLRestriction("deleted_at is null")
public class SuggestedTeamMember extends BaseEntity {

    @Column(name = "suggested_team_id", nullable = false, updatable = false)
    private UUID suggestedTeamId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false)
    private CreativeRole role;

    @Column(name = "rate", nullable = false, precision = 12, scale = 3)
    private BigDecimal rate;

    protected SuggestedTeamMember() {
        // JPA
    }

    public SuggestedTeamMember(UUID suggestedTeamId, UUID creatorId, CreativeRole role, BigDecimal rate) {
        this.suggestedTeamId = suggestedTeamId;
        this.creatorId = creatorId;
        this.role = role;
        this.rate = rate;
    }

    public UUID getSuggestedTeamId() {
        return suggestedTeamId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public CreativeRole getRole() {
        return role;
    }

    public BigDecimal getRate() {
        return rate;
    }
}
