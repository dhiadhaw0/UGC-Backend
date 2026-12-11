package com.yougc.controller;

import com.yougc.dto.Commands.AvailabilityUpdate;
import com.yougc.dto.Commands.CreatorSearchCriteria;
import com.yougc.dto.Commands.CreatorUpdate;
import com.yougc.dto.Commands.PortfolioItemCreate;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.EarningsDtos.EarningsView;
import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.AvailabilityView;
import com.yougc.dto.Views.CreatorSummaryView;
import com.yougc.dto.Views.CreatorView;
import com.yougc.dto.Views.PortfolioItemView;
import com.yougc.security.CurrentUser;
import com.yougc.service.AvailabilityService;
import com.yougc.service.CreatorProfileService;
import com.yougc.service.CreatorSearchService;
import com.yougc.service.EarningsService;
import com.yougc.service.PortfolioService;
import com.yougc.service.StorageService;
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

@RestController
@RequestMapping("/api/v1/creators")
@Tag(name = "creator profile")
public class CreatorController {

    private final CreatorProfileService profiles;
    private final CreatorSearchService search;
    private final PortfolioService portfolio;
    private final AvailabilityService availability;
    private final EarningsService earnings;

    public CreatorController(CreatorProfileService profiles, CreatorSearchService search,
                             PortfolioService portfolio, AvailabilityService availability, EarningsService earnings) {
        this.profiles = profiles;
        this.search = search;
        this.portfolio = portfolio;
        this.availability = availability;
        this.earnings = earnings;
    }

    @GetMapping("/me/earnings")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Gains du créateur connecté : totaux par devise (séquestre, versé, commission, remboursé) et liste paginée de ses parts")
    public EarningsView myEarnings(@ParameterObject Pageable pageable) {
        return earnings.earningsOf(CurrentUser.id(), pageable);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BRAND','ADMIN')")
    @Operation(summary = "Recherche de créateurs vérifiés (rôle, pays, palier, tarif, disponibilité) — paginée")
    public PageResponse<CreatorSummaryView> search(@ParameterObject @Valid CreatorSearchCriteria criteria,
                                                   @ParameterObject Pageable pageable) {
        return search.search(criteria, pageable);
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Profil du créateur connecté")
    public CreatorView me() {
        return profiles.getByUserId(CurrentUser.id());
    }

    @PutMapping("/me")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Met à jour le profil du créateur connecté")
    public CreatorView update(@Valid @RequestBody CreatorUpdate request) {
        return profiles.update(CurrentUser.id(), request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Profil d'un créateur (visible s'il est vérifié, ou pour son propriétaire / un admin)")
    public CreatorView byId(@PathVariable UUID id) {
        return profiles.getVisible(id, CurrentUser.id(), CurrentUser.hasRole("ADMIN"));
    }

    @PostMapping("/me/portfolio/presign")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "URL pré-signée pour envoyer un fichier du portfolio directement dans le stockage")
    public StorageService.PresignedUpload presign(@Valid @RequestBody PresignRequest request) {
        return portfolio.presign(CurrentUser.id(), request);
    }

    @PostMapping("/me/portfolio")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ajoute au portfolio un fichier déjà envoyé via l'URL pré-signée")
    public PortfolioItemView addPortfolioItem(@Valid @RequestBody PortfolioItemCreate request) {
        return portfolio.add(CurrentUser.id(), request);
    }

    @DeleteMapping("/me/portfolio/{itemId}")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire un élément du portfolio (suppression logique)")
    public void deletePortfolioItem(@PathVariable UUID itemId) {
        portfolio.delete(CurrentUser.id(), itemId);
    }

    @PutMapping("/me/availability")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Remplace le calendrier de disponibilité et d'indisponibilité")
    public List<AvailabilityView> replaceAvailability(@Valid @RequestBody AvailabilityUpdate request) {
        return availability.replace(CurrentUser.id(), request.entries());
    }
}
