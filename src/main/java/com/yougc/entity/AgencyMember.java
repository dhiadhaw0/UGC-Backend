package com.yougc.entity;

import com.yougc.enums.AgencyMemberStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Un créateur dans une agence, avec sa part des revenus en points de base (10 000 = 100 %). */
@Entity
@Table(name = "agency_members")
@SQLRestriction("deleted_at is null")
public class AgencyMember extends BaseEntity {

    @Column(name = "agency_id", nullable = false, updatable = false)
    private UUID agencyId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AgencyMemberStatus status;

    @Column(name = "share_bps", nullable = false)
    private int shareBps;

    @Column(name = "joined_at")
    private Instant joinedAt;

    protected AgencyMember() {
        // JPA
    }

    private AgencyMember(UUID agencyId, UUID creatorId, AgencyMemberStatus status, int shareBps, Instant joinedAt) {
        this.agencyId = agencyId;
        this.creatorId = creatorId;
        this.status = status;
        this.shareBps = shareBps;
        this.joinedAt = joinedAt;
    }

    /** Le propriétaire : actif d'emblée, avec 100 % des revenus tant que personne n'a rejoint l'agence. */
    public static AgencyMember owner(UUID agencyId, UUID creatorId, Instant now) {
        return new AgencyMember(agencyId, creatorId, AgencyMemberStatus.ACTIVE, 10_000, now);
    }

    public static AgencyMember invited(UUID agencyId, UUID creatorId) {
        return new AgencyMember(agencyId, creatorId, AgencyMemberStatus.INVITED, 0, null);
    }

    public void activate(Instant now) {
        this.status = AgencyMemberStatus.ACTIVE;
        this.joinedAt = now;
        this.shareBps = 0;
    }

    public void leave(AgencyMemberStatus status) {
        this.status = status;
        this.shareBps = 0;
    }

    public void setShareBps(int shareBps) {
        this.shareBps = shareBps;
    }

    public boolean isActive() {
        return status == AgencyMemberStatus.ACTIVE;
    }

    public UUID getAgencyId() {
        return agencyId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public AgencyMemberStatus getStatus() {
        return status;
    }

    public int getShareBps() {
        return shareBps;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }
}
