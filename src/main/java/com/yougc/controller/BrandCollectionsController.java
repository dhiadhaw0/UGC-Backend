package com.yougc.controller;

import com.yougc.dto.CreatorCollectionsDtos.CreatorListRequest;
import com.yougc.dto.CreatorCollectionsDtos.CreatorListView;
import com.yougc.dto.CreatorCollectionsDtos.FavoriteIdsView;
import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.CreatorSummaryView;
import com.yougc.security.CurrentUser;
import com.yougc.service.CreatorCollectionsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Découverte de la marque connectée : favoris, listes sauvegardées, récemment vus et recommandations. */
@RestController
@RequestMapping("/api/v1/brands/me")
@PreAuthorize("hasRole('BRAND')")
@Tag(name = "brand collections")
public class BrandCollectionsController {

    private final CreatorCollectionsService collections;

    public BrandCollectionsController(CreatorCollectionsService collections) {
        this.collections = collections;
    }

    @GetMapping("/favorites")
    @Operation(summary = "Mes créateurs favoris, du plus récent au plus ancien")
    public PageResponse<CreatorSummaryView> myFavoriteCreators(@ParameterObject Pageable pageable) {
        return collections.favorites(CurrentUser.id(), pageable);
    }

    @GetMapping("/favorite-ids")
    @Operation(summary = "Identifiants de mes créateurs favoris (pour afficher le cœur)")
    public FavoriteIdsView myFavoriteIds() {
        return collections.favoriteIds(CurrentUser.id());
    }

    @PutMapping("/favorites/{creatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Ajoute un créateur vérifié aux favoris (sans effet s'il y est déjà ; 422 FAVORITE_LIMIT_REACHED à 500)")
    public void addFavoriteCreator(@PathVariable UUID creatorId) {
        collections.addFavorite(CurrentUser.id(), creatorId);
    }

    @DeleteMapping("/favorites/{creatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire un créateur des favoris (sans effet s'il n'y est pas)")
    public void removeFavoriteCreator(@PathVariable UUID creatorId) {
        collections.removeFavorite(CurrentUser.id(), creatorId);
    }

    @GetMapping("/creator-lists")
    @Operation(summary = "Mes listes de créateurs, avec le nombre de créateurs de chacune")
    public List<CreatorListView> myCreatorLists() {
        return collections.lists(CurrentUser.id());
    }

    @PostMapping("/creator-lists")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée une liste (409 LIST_NAME_TAKEN ; 422 LIST_LIMIT_REACHED à 20 listes)")
    public CreatorListView createCreatorList(@Valid @RequestBody CreatorListRequest request) {
        return collections.createList(CurrentUser.id(), request);
    }

    @PutMapping("/creator-lists/{listId}")
    @Operation(summary = "Renomme une de mes listes (404 si elle n'est pas à moi)")
    public CreatorListView renameCreatorList(@PathVariable UUID listId, @Valid @RequestBody CreatorListRequest request) {
        return collections.renameList(CurrentUser.id(), listId, request);
    }

    @DeleteMapping("/creator-lists/{listId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime une de mes listes (404 si elle n'est pas à moi)")
    public void deleteCreatorList(@PathVariable UUID listId) {
        collections.deleteList(CurrentUser.id(), listId);
    }

    @GetMapping("/creator-lists/{listId}/creators")
    @Operation(summary = "Créateurs d'une de mes listes, du plus récemment ajouté au plus ancien")
    public PageResponse<CreatorSummaryView> creatorsOfList(@PathVariable UUID listId, @ParameterObject Pageable pageable) {
        return collections.listCreators(CurrentUser.id(), listId, pageable);
    }

    @PutMapping("/creator-lists/{listId}/creators/{creatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Ajoute un créateur vérifié à une de mes listes (sans effet s'il y est ; 422 LIST_FULL à 200)")
    public void addCreatorToList(@PathVariable UUID listId, @PathVariable UUID creatorId) {
        collections.addToList(CurrentUser.id(), listId, creatorId);
    }

    @DeleteMapping("/creator-lists/{listId}/creators/{creatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire un créateur d'une de mes listes (sans effet s'il n'y est pas)")
    public void removeCreatorFromList(@PathVariable UUID listId, @PathVariable UUID creatorId) {
        collections.removeFromList(CurrentUser.id(), listId, creatorId);
    }

    @PostMapping("/recently-viewed/{creatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Note qu'un créateur vérifié vient d'être consulté (les 20 derniers sont gardés)")
    public void recordCreatorView(@PathVariable UUID creatorId) {
        collections.recordView(CurrentUser.id(), creatorId);
    }

    @GetMapping("/recently-viewed")
    @Operation(summary = "Créateurs que j'ai consultés récemment, du plus récent au plus ancien (20 au plus)")
    public List<CreatorSummaryView> recentlyViewedCreators() {
        return collections.recentlyViewed(CurrentUser.id());
    }

    @GetMapping("/recommended-creators")
    @Operation(summary = "Créateurs recommandés (10 au plus) : mêmes métiers que mes favoris, consultations et réservations, les mieux notés")
    public List<CreatorSummaryView> recommendedCreators() {
        return collections.recommended(CurrentUser.id());
    }
}
