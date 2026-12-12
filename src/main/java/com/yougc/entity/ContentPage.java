package com.yougc.entity;

import com.yougc.enums.ContentKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;

/**
 * Page de contenu public (texte légal, question de FAQ, article, page de métier), identifiée par
 * (famille, identifiant court, langue). Éditée par l'admin ; lisible sans connexion quand elle est publiée.
 */
@Entity
@Table(name = "content_pages")
@SQLRestriction("deleted_at is null")
public class ContentPage extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 12)
    private ContentKind kind;

    @Column(name = "slug", nullable = false, length = 80)
    private String slug;

    @Column(name = "language", nullable = false, length = 2)
    private String language;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "summary")
    private String summary;

    @Column(name = "body", nullable = false)
    private String body;

    @Column(name = "category")
    private String category;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 100;

    @Column(name = "published", nullable = false)
    private boolean published = true;

    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    protected ContentPage() {
        // JPA
    }

    public ContentPage(ContentKind kind, String slug, String language, Instant now) {
        this.kind = kind;
        this.slug = slug;
        this.language = language;
        this.publishedAt = now;
    }

    public void update(String title, String summary, String body, String category, int sortOrder, boolean published,
                       Instant now) {
        this.title = title;
        this.summary = summary;
        this.body = body;
        this.category = category;
        this.sortOrder = sortOrder;
        if (published && !this.published) {
            this.publishedAt = now; // republier = nouvelle date de publication
        }
        this.published = published;
    }

    public ContentKind getKind() {
        return kind;
    }

    public String getSlug() {
        return slug;
    }

    public String getLanguage() {
        return language;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public String getBody() {
        return body;
    }

    public String getCategory() {
        return category;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isPublished() {
        return published;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
