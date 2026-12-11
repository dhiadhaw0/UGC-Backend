package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

/** Modèle de contrat administré (texte avec variables {{...}}). Les contrats déjà créés gardent leur propre texte. */
@Entity
@Table(name = "contract_templates")
@SQLRestriction("deleted_at is null")
public class ContractTemplate extends BaseEntity {

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "language", nullable = false, length = 2)
    private String language;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "body", nullable = false)
    private String body;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected ContractTemplate() {
        // JPA
    }

    public ContractTemplate(String code, String language, String title, String body) {
        this.code = code;
        this.language = language;
        this.title = title;
        this.body = body;
    }

    public void update(String title, String body, boolean active) {
        this.title = title;
        this.body = body;
        this.active = active;
    }

    public String getCode() {
        return code;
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

    public boolean isActive() {
        return active;
    }
}
