package com.yougc.service;

import com.yougc.dto.ContentDtos.ContentPageRequest;
import com.yougc.dto.ContentDtos.ContentPageSummary;
import com.yougc.dto.ContentDtos.ContentPageView;
import com.yougc.entity.ContentPage;
import com.yougc.enums.ContentKind;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.ContentPageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Contenu public (lisible sans connexion) et son administration. Une page absente dans la langue demandée est
 * servie dans la langue de repli (français), jamais en erreur : un visiteur arabe voit le texte français tant
 * que la traduction n'existe pas.
 */
@Service
public class ContentService {

    static final String FALLBACK_LANGUAGE = "fr";

    private final ContentPageRepository pages;
    private final AuditService audit;
    private final Clock clock;

    public ContentService(ContentPageRepository pages, AuditService audit, Clock clock) {
        this.pages = pages;
        this.audit = audit;
        this.clock = clock;
    }

    /** Liste publique d'une famille : une entrée par identifiant, dans la langue demandée ou, à défaut, en français. */
    @Transactional(readOnly = true)
    public List<ContentPageSummary> list(ContentKind kind, String language, String category) {
        String lang = normalize(language);
        Map<String, ContentPage> bySlug = new LinkedHashMap<>();
        List<ContentPage> published = pages.findByKindAndPublishedTrueOrderBySortOrderAscPublishedAtDesc(kind);
        for (ContentPage p : published) { // d'abord le repli, puis la langue demandée l'écrase
            if (p.getLanguage().equals(FALLBACK_LANGUAGE)) {
                bySlug.put(p.getSlug(), p);
            }
        }
        for (ContentPage p : published) {
            if (p.getLanguage().equals(lang)) {
                bySlug.put(p.getSlug(), p);
            }
        }
        return bySlug.values().stream()
                .filter(p -> category == null || category.isBlank() || category.equalsIgnoreCase(p.getCategory()))
                .sorted(java.util.Comparator.comparingInt(ContentPage::getSortOrder)
                        .thenComparing(ContentPage::getPublishedAt, java.util.Comparator.reverseOrder()))
                .map(ContentService::summary)
                .toList();
    }

    /** Page publiée : langue demandée, sinon français ; 404 si elle n'existe dans aucune des deux. */
    @Transactional(readOnly = true)
    public ContentPageView get(ContentKind kind, String slug, String language) {
        String lang = normalize(language);
        return pages.findByKindAndSlugAndLanguageAndPublishedTrue(kind, slug, lang)
                .or(() -> pages.findByKindAndSlugAndLanguageAndPublishedTrue(kind, slug, FALLBACK_LANGUAGE))
                .map(ContentService::view)
                .orElseThrow(() -> new ResourceNotFoundException("content page", slug));
    }

    @Transactional(readOnly = true)
    public List<ContentPageView> adminList(ContentKind kind) {
        List<ContentPage> all = kind == null ? pages.findAllByOrderByKindAscSlugAscLanguageAsc()
                : pages.findByKindOrderBySlugAscLanguageAsc(kind);
        return all.stream().map(ContentService::view).toList();
    }

    @Transactional
    public ContentPageView create(UUID adminId, ContentPageRequest request) {
        if (pages.existsByKindAndSlugAndLanguage(request.kind(), request.slug(), request.language())) {
            throw new ConflictException("CONTENT_ALREADY_EXISTS", "A page with this kind, slug and language already exists");
        }
        ContentPage page = new ContentPage(request.kind(), request.slug(), request.language(), clock.instant());
        apply(page, request);
        pages.save(page);
        audit.record(adminId, "CONTENT_PAGE_CREATED", "ContentPage", page.getId(), Map.of(),
                Map.of("kind", page.getKind().name(), "slug", page.getSlug(), "language", page.getLanguage()));
        return view(page);
    }

    @Transactional
    public ContentPageView update(UUID adminId, UUID id, ContentPageRequest request) {
        ContentPage page = pages.findById(id).orElseThrow(() -> new ResourceNotFoundException("content page", id));
        Map<String, Object> before = Map.of("title", page.getTitle(), "published", page.isPublished());
        apply(page, request); // famille, identifiant et langue restent ceux de la page
        pages.flush();
        audit.record(adminId, "CONTENT_PAGE_UPDATED", "ContentPage", id, before,
                Map.of("title", page.getTitle(), "published", page.isPublished()));
        return view(page);
    }

    @Transactional
    public void delete(UUID adminId, UUID id) {
        ContentPage page = pages.findById(id).orElseThrow(() -> new ResourceNotFoundException("content page", id));
        page.markDeleted(clock.instant());
        audit.record(adminId, "CONTENT_PAGE_DELETED", "ContentPage", id,
                Map.of("kind", page.getKind().name(), "slug", page.getSlug(), "language", page.getLanguage()), Map.of());
    }

    private void apply(ContentPage page, ContentPageRequest r) {
        String summary = r.summary() == null || r.summary().isBlank() ? null : r.summary().trim();
        String category = r.category() == null || r.category().isBlank() ? null : r.category().trim().toUpperCase();
        page.update(r.title().trim(), summary, r.body().strip(), category,
                r.sortOrder() == null ? 100 : r.sortOrder(), r.published() == null || r.published(), clock.instant());
    }

    private static String normalize(String language) {
        if (language == null) {
            return FALLBACK_LANGUAGE;
        }
        String l = language.trim().toLowerCase();
        return l.equals("en") || l.equals("ar") ? l : FALLBACK_LANGUAGE;
    }

    static ContentPageSummary summary(ContentPage p) {
        return new ContentPageSummary(p.getId(), p.getKind(), p.getSlug(), p.getLanguage(), p.getTitle(), p.getSummary(),
                p.getCategory(), p.getSortOrder(), p.getPublishedAt());
    }

    static ContentPageView view(ContentPage p) {
        return new ContentPageView(p.getId(), p.getKind(), p.getSlug(), p.getLanguage(), p.getTitle(), p.getSummary(),
                p.getBody(), p.getCategory(), p.getSortOrder(), p.isPublished(), p.getPublishedAt(), p.getUpdatedAt());
    }
}
