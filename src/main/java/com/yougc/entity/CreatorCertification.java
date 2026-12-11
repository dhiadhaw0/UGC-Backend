package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Certification déclarée par un créateur (déclarative : le serveur ne la vérifie pas). */
@Entity
@Table(name = "creator_certifications")
@SQLRestriction("deleted_at is null")
public class CreatorCertification extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "issuer")
    private String issuer;

    @Column(name = "year")
    private Integer year;

    @Column(name = "credential_url")
    private String credentialUrl;

    protected CreatorCertification() {
        // JPA
    }

    public CreatorCertification(UUID creatorId, String name, String issuer, Integer year, String credentialUrl) {
        this.creatorId = creatorId;
        this.name = name;
        this.issuer = issuer;
        this.year = year;
        this.credentialUrl = credentialUrl;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getName() {
        return name;
    }

    public String getIssuer() {
        return issuer;
    }

    public Integer getYear() {
        return year;
    }

    public String getCredentialUrl() {
        return credentialUrl;
    }
}
