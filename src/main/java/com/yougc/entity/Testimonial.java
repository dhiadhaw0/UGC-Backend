package com.yougc.entity;

import com.yougc.enums.TestimonialKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;

/**
 * Témoignage saisi par l'admin pour l'accueil public. Publiable seulement quand l'accord de la personne
 * (citation et photo) est confirmé : la base le refuse aussi.
 */
@Entity
@Table(name = "testimonials")
@SQLRestriction("deleted_at is null")
public class Testimonial extends BaseEntity {

    @Column(name = "language", nullable = false, length = 2)
    private String language;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private TestimonialKind kind;

    @Column(name = "author_name", nullable = false)
    private String authorName;

    @Column(name = "author_label")
    private String authorLabel;

    @Column(name = "quote", nullable = false)
    private String quote;

    @Column(name = "photo_url")
    private String photoUrl;

    @Column(name = "consent_confirmed", nullable = false)
    private boolean consentConfirmed;

    @Column(name = "published", nullable = false)
    private boolean published;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 100;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected Testimonial() {
        // JPA
    }

    public Testimonial(String language, TestimonialKind kind) {
        this.language = language;
        this.kind = kind;
    }

    public void update(TestimonialKind kind, String authorName, String authorLabel, String quote, String photoUrl,
                       boolean consentConfirmed, boolean published, int sortOrder, Instant now) {
        this.kind = kind;
        this.authorName = authorName;
        this.authorLabel = authorLabel;
        this.quote = quote;
        this.photoUrl = photoUrl;
        this.consentConfirmed = consentConfirmed;
        this.sortOrder = sortOrder;
        if (published && !this.published) {
            this.publishedAt = now;
        }
        this.published = published;
    }

    public String getLanguage() {
        return language;
    }

    public TestimonialKind getKind() {
        return kind;
    }

    public String getAuthorName() {
        return authorName;
    }

    public String getAuthorLabel() {
        return authorLabel;
    }

    public String getQuote() {
        return quote;
    }

    public String getPhotoUrl() {
        return photoUrl;
    }

    public boolean isConsentConfirmed() {
        return consentConfirmed;
    }

    public boolean isPublished() {
        return published;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
