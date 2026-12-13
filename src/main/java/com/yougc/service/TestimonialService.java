package com.yougc.service;

import com.yougc.dto.TestimonialDtos.TestimonialAdminView;
import com.yougc.dto.TestimonialDtos.TestimonialRequest;
import com.yougc.dto.TestimonialDtos.TestimonialView;
import com.yougc.entity.Testimonial;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.TestimonialRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Témoignages de l'accueil public. Saisis par l'admin ; un témoignage n'est visible que s'il est publié, et il ne peut
 * l'être qu'avec l'accord confirmé de la personne (citation et photo). La photo est un lien https : rien n'est téléversé.
 */
@Service
public class TestimonialService {

    static final String FALLBACK_LANGUAGE = "fr";
    /** Nombre maximal de témoignages montrés à un visiteur. */
    static final int PUBLIC_LIMIT = 6;

    private final TestimonialRepository testimonials;
    private final AuditService audit;
    private final Clock clock;

    public TestimonialService(TestimonialRepository testimonials, AuditService audit, Clock clock) {
        this.testimonials = testimonials;
        this.audit = audit;
        this.clock = clock;
    }

    /** Témoignages publiés dans la langue demandée ; à défaut de témoignage dans cette langue, ceux en français. */
    @Transactional(readOnly = true)
    public List<TestimonialView> publicList(String language) {
        String lang = normalize(language);
        List<Testimonial> list = testimonials.findByLanguageAndPublishedTrueOrderBySortOrderAscPublishedAtDesc(lang);
        if (list.isEmpty() && !lang.equals(FALLBACK_LANGUAGE)) {
            list = testimonials.findByLanguageAndPublishedTrueOrderBySortOrderAscPublishedAtDesc(FALLBACK_LANGUAGE);
        }
        return list.stream().limit(PUBLIC_LIMIT).map(TestimonialService::publicView).toList();
    }

    @Transactional(readOnly = true)
    public List<TestimonialAdminView> adminList() {
        return testimonials.findAllByOrderByLanguageAscSortOrderAscCreatedAtDesc().stream()
                .map(TestimonialService::adminView).toList();
    }

    @Transactional
    public TestimonialAdminView create(UUID adminId, TestimonialRequest request) {
        Testimonial t = new Testimonial(request.language(), request.kind());
        apply(t, request);
        testimonials.save(t);
        audit.record(adminId, "TESTIMONIAL_CREATED", "Testimonial", t.getId(), Map.of(),
                Map.of("language", t.getLanguage(), "published", t.isPublished()));
        return adminView(t);
    }

    @Transactional
    public TestimonialAdminView update(UUID adminId, UUID id, TestimonialRequest request) {
        Testimonial t = testimonials.findById(id).orElseThrow(() -> new ResourceNotFoundException("testimonial", id));
        Map<String, Object> before = Map.of("published", t.isPublished(), "consentConfirmed", t.isConsentConfirmed());
        apply(t, request); // la langue reste celle du témoignage
        testimonials.flush();
        audit.record(adminId, "TESTIMONIAL_UPDATED", "Testimonial", id, before,
                Map.of("published", t.isPublished(), "consentConfirmed", t.isConsentConfirmed()));
        return adminView(t);
    }

    @Transactional
    public void delete(UUID adminId, UUID id) {
        Testimonial t = testimonials.findById(id).orElseThrow(() -> new ResourceNotFoundException("testimonial", id));
        t.markDeleted(clock.instant());
        audit.record(adminId, "TESTIMONIAL_DELETED", "Testimonial", id,
                Map.of("language", t.getLanguage(), "published", t.isPublished()), Map.of());
    }

    private void apply(Testimonial t, TestimonialRequest r) {
        boolean consent = r.consentConfirmed() != null && r.consentConfirmed();
        boolean published = r.published() != null && r.published();
        if (published && !consent) {
            throw new BusinessRuleException("TESTIMONIAL_CONSENT_REQUIRED",
                    "A testimonial can only be published once the person's consent is confirmed");
        }
        String label = r.authorLabel() == null || r.authorLabel().isBlank() ? null : r.authorLabel().trim();
        t.update(r.kind(), r.authorName().trim(), label, r.quote().trim(), photo(r.photoUrl()), consent, published,
                r.sortOrder() == null ? 100 : r.sortOrder(), clock.instant());
    }

    /** Lien https avec un nom d'hôte, sinon 422 ; vide = pas de photo. */
    private static String photo(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String url = raw.trim();
        try {
            URI uri = URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return url;
            }
        } catch (IllegalArgumentException ignored) {
            // traité comme un lien invalide
        }
        throw new BusinessRuleException("TESTIMONIAL_PHOTO_INVALID", "The photo must be an https link");
    }

    private static String normalize(String language) {
        if (language == null) {
            return FALLBACK_LANGUAGE;
        }
        String l = language.trim().toLowerCase();
        return l.equals("en") || l.equals("ar") ? l : FALLBACK_LANGUAGE;
    }

    static TestimonialView publicView(Testimonial t) {
        return new TestimonialView(t.getId(), t.getKind(), t.getAuthorName(), t.getAuthorLabel(), t.getQuote(),
                t.getPhotoUrl(), t.getLanguage());
    }

    static TestimonialAdminView adminView(Testimonial t) {
        return new TestimonialAdminView(t.getId(), t.getLanguage(), t.getKind(), t.getAuthorName(), t.getAuthorLabel(),
                t.getQuote(), t.getPhotoUrl(), t.isConsentConfirmed(), t.isPublished(), t.getSortOrder(),
                t.getPublishedAt(), t.getUpdatedAt());
    }
}
