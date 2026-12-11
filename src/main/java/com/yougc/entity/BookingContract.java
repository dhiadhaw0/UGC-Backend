package com.yougc.entity;

import com.yougc.enums.ContractStatus;
import com.yougc.enums.UsageScope;
import com.yougc.util.Currencies;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Contrat de cession entre la marque d'une réservation et l'un de ses créateurs. Brouillon modifiable ; une fois
 * proposé, le contenu est gelé (empreinte) et ne change plus : on crée une nouvelle version.
 */
@Entity
@Table(name = "booking_contracts")
@SQLRestriction("deleted_at is null")
public class BookingContract extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "template_id", updatable = false)
    private UUID templateId;

    @Column(name = "language", nullable = false, length = 2, updatable = false)
    private String language;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "body", nullable = false)
    private String body;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "contract_usage_scopes", joinColumns = @JoinColumn(name = "contract_id"))
    @Column(name = "scope", nullable = false)
    @Enumerated(EnumType.STRING)
    private Set<UsageScope> usageScopes = EnumSet.noneOf(UsageScope.class);

    @Column(name = "territory_codes")
    private String territoryCodes;

    @Column(name = "perpetual", nullable = false)
    private boolean perpetual;

    @Column(name = "usage_months")
    private Integer usageMonths;

    @Column(name = "exclusivity_months", nullable = false)
    private int exclusivityMonths;

    @Column(name = "exclusivity_note")
    private String exclusivityNote;

    @Column(name = "fee", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal fee;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency = Currencies.PLATFORM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ContractStatus status = ContractStatus.DRAFT;

    @Column(name = "version", nullable = false, updatable = false)
    private int version = 1;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "proposed_at")
    private Instant proposedAt;

    @Column(name = "decline_reason")
    private String declineReason;

    @Column(name = "declined_at")
    private Instant declinedAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected BookingContract() {
        // JPA
    }

    public BookingContract(UUID bookingId, UUID creatorId, UUID templateId, String language, BigDecimal fee, String currency,
                           int version, UUID createdBy) {
        this.bookingId = bookingId;
        this.creatorId = creatorId;
        this.templateId = templateId;
        this.language = language;
        this.fee = fee;
        this.currency = currency;
        this.version = version;
        this.createdBy = createdBy;
        this.title = "";
        this.body = "";
    }

    /** Conditions et texte d'un brouillon (le texte est rendu depuis le modèle par le service). */
    public void editDraft(String title, String body, Set<UsageScope> scopes, String territoryCodes, boolean perpetual,
                          Integer usageMonths, int exclusivityMonths, String exclusivityNote) {
        this.title = title;
        this.body = body;
        this.usageScopes.clear();
        this.usageScopes.addAll(scopes);
        this.territoryCodes = territoryCodes;
        this.perpetual = perpetual;
        this.usageMonths = perpetual ? null : usageMonths;
        this.exclusivityMonths = exclusivityMonths;
        this.exclusivityNote = exclusivityNote;
    }

    /** Gèle le contenu : texte final et empreinte. */
    public void propose(String finalBody, String hash, Instant when) {
        this.body = finalBody;
        this.contentHash = hash;
        this.proposedAt = when;
        this.status = ContractStatus.PROPOSED;
    }

    public void applyStatus(ContractStatus status) {
        this.status = status;
    }

    public void decline(String reason, Instant when) {
        this.status = ContractStatus.DECLINED;
        this.declineReason = reason;
        this.declinedAt = when;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public String getLanguage() {
        return language;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public Set<UsageScope> getUsageScopes() {
        return usageScopes;
    }

    public String getTerritoryCodes() {
        return territoryCodes;
    }

    public boolean isPerpetual() {
        return perpetual;
    }

    public Integer getUsageMonths() {
        return usageMonths;
    }

    public int getExclusivityMonths() {
        return exclusivityMonths;
    }

    public String getExclusivityNote() {
        return exclusivityNote;
    }

    public BigDecimal getFee() {
        return fee;
    }

    public String getCurrency() {
        return currency;
    }

    public ContractStatus getStatus() {
        return status;
    }

    public int getVersion() {
        return version;
    }

    public String getContentHash() {
        return contentHash;
    }

    public Instant getProposedAt() {
        return proposedAt;
    }

    public String getDeclineReason() {
        return declineReason;
    }

    public Instant getDeclinedAt() {
        return declinedAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
