package com.yougc.controller;

import com.yougc.dto.ContentDtos.ContentPageRequest;
import com.yougc.dto.ContentDtos.ContentPageSummary;
import com.yougc.dto.ContentDtos.ContentPageView;
import com.yougc.enums.ContentKind;
import com.yougc.security.CurrentUser;
import com.yougc.service.ContentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Contenu public (sans connexion) : textes légaux, FAQ, ressources, pages par métier ; administration par l'admin. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "content")
public class ContentController {

    private final ContentService content;

    public ContentController(ContentService content) {
        this.content = content;
    }

    @GetMapping("/content/pages")
    @Operation(summary = "Pages publiées d'une famille (public) : langue demandée ou, à défaut, français")
    public List<ContentPageSummary> contentPages(@RequestParam ContentKind kind,
                                                 @RequestParam(required = false) String language,
                                                 @RequestParam(required = false) String category) {
        return content.list(kind, language, category);
    }

    @GetMapping("/content/pages/{kind}/{slug}")
    @Operation(summary = "Une page publiée (public) : langue demandée ou, à défaut, français ; 404 sinon")
    public ContentPageView contentPage(@PathVariable ContentKind kind, @PathVariable String slug,
                                       @RequestParam(required = false) String language) {
        return content.get(kind, slug, language);
    }

    @GetMapping("/admin/content/pages")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Toutes les pages de contenu, publiées ou non (filtrables par famille)")
    public List<ContentPageView> adminContentPages(@RequestParam(required = false) ContentKind kind) {
        return content.adminList(kind);
    }

    @PostMapping("/admin/content/pages")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée une page (409 CONTENT_ALREADY_EXISTS pour une même famille, un même identifiant et une même langue)")
    public ContentPageView createContentPage(@Valid @RequestBody ContentPageRequest request) {
        return content.create(CurrentUser.id(), request);
    }

    @PutMapping("/admin/content/pages/{pageId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Modifie une page (famille, identifiant et langue ne changent pas)")
    public ContentPageView updateContentPage(@PathVariable UUID pageId, @Valid @RequestBody ContentPageRequest request) {
        return content.update(CurrentUser.id(), pageId, request);
    }

    @DeleteMapping("/admin/content/pages/{pageId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime une page")
    public void deleteContentPage(@PathVariable UUID pageId) {
        content.delete(CurrentUser.id(), pageId);
    }
}
