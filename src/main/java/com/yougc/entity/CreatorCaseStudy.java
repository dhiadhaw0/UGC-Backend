package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Étude de cas détaillée d'un créateur : contexte, démarche, résultat. */
@Entity
@Table(name = "creator_case_studies")
@SQLRestriction("deleted_at is null")
public class CreatorCaseStudy extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "client_name")
    private String clientName;

    @Column(name = "challenge")
    private String challenge;

    @Column(name = "solution")
    private String solution;

    @Column(name = "result")
    private String result;

    @Column(name = "link_url")
    private String linkUrl;

    @Column(name = "position", nullable = false)
    private int position;

    protected CreatorCaseStudy() {
        // JPA
    }

    public CreatorCaseStudy(UUID creatorId, int position) {
        this.creatorId = creatorId;
        this.position = position;
    }

    public void update(String title, String clientName, String challenge, String solution, String result,
                       String linkUrl) {
        this.title = title;
        this.clientName = clientName;
        this.challenge = challenge;
        this.solution = solution;
        this.result = result;
        this.linkUrl = linkUrl;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getTitle() {
        return title;
    }

    public String getClientName() {
        return clientName;
    }

    public String getChallenge() {
        return challenge;
    }

    public String getSolution() {
        return solution;
    }

    public String getResult() {
        return result;
    }

    public String getLinkUrl() {
        return linkUrl;
    }

    public int getPosition() {
        return position;
    }
}
