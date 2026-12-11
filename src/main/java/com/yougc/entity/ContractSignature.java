package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Signature d'une partie : nom saisi, horodatage et empreinte du contenu signé. Jamais modifiée. */
@Entity
@Table(name = "contract_signatures")
@SQLRestriction("deleted_at is null")
public class ContractSignature extends BaseEntity {

    @Column(name = "contract_id", nullable = false, updatable = false)
    private UUID contractId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "role", nullable = false, updatable = false)
    private String role;

    @Column(name = "signed_name", nullable = false, updatable = false)
    private String signedName;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "content_hash", nullable = false, length = 64, updatable = false)
    private String contentHash;

    @Column(name = "signed_at", nullable = false, updatable = false)
    private Instant signedAt;

    protected ContractSignature() {
        // JPA
    }

    public ContractSignature(UUID contractId, UUID userId, String role, String signedName, String contentHash, Instant signedAt) {
        this.contractId = contractId;
        this.userId = userId;
        this.role = role;
        this.signedName = signedName;
        this.contentHash = contentHash;
        this.signedAt = signedAt;
    }

    public UUID getContractId() {
        return contractId;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getRole() {
        return role;
    }

    public String getSignedName() {
        return signedName;
    }

    public String getContentHash() {
        return contentHash;
    }

    public Instant getSignedAt() {
        return signedAt;
    }
}
