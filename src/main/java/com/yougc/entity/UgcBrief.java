package com.yougc.entity;

import com.yougc.enums.UgcBriefSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Brief créatif d'une campagne (un par campagne) : texte, ton, consignes et contenus attendus. */
@Entity
@Table(name = "ugc_briefs")
@SQLRestriction("deleted_at is null")
public class UgcBrief extends BaseEntity {

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "generated_text", nullable = false)
    private String generatedText;

    @Column(name = "tone")
    private String tone;

    @Column(name = "guidelines")
    private String guidelines;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deliverables", nullable = false)
    private List<Map<String, Object>> deliverables = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "generated_by", nullable = false)
    private UgcBriefSource generatedBy;

    @Column(name = "model_version")
    private String modelVersion;

    protected UgcBrief() {
        // JPA
    }

    public UgcBrief(UUID campaignId) {
        this.campaignId = campaignId;
    }

    public void write(String text, String tone, String guidelines, List<Map<String, Object>> deliverables,
                      UgcBriefSource source, String modelVersion) {
        this.generatedText = text;
        this.tone = tone;
        this.guidelines = guidelines;
        this.deliverables = deliverables;
        this.generatedBy = source;
        this.modelVersion = modelVersion;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public String getGeneratedText() {
        return generatedText;
    }

    public String getTone() {
        return tone;
    }

    public String getGuidelines() {
        return guidelines;
    }

    public List<Map<String, Object>> getDeliverables() {
        return deliverables;
    }

    public UgcBriefSource getGeneratedBy() {
        return generatedBy;
    }

    public String getModelVersion() {
        return modelVersion;
    }
}
