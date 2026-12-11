package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.UgcDtos.OfferView;
import com.yougc.dto.UgcDtos.TaxonomyView;
import com.yougc.dto.UgcDtos.UgcProfileUpdate;
import com.yougc.dto.UgcDtos.UgcProfileView;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.CreatorTaxonomyService;
import com.yougc.service.OfferService;
import com.yougc.service.UgcProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Côté créateur : profil UGC, taxonomie, offres de campagne. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "ugc")
public class UgcCreatorController {

    private final UgcProfileService profiles;
    private final CreatorTaxonomyService taxonomy;
    private final OfferService offers;

    public UgcCreatorController(UgcProfileService profiles, CreatorTaxonomyService taxonomy, OfferService offers) {
        this.profiles = profiles;
        this.taxonomy = taxonomy;
        this.offers = offers;
    }

    @GetMapping("/creators/me/ugc-profile")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mon profil UGC (réseau, audience, tarif, scores calculés par la plateforme)")
    public UgcProfileView myProfile() {
        return profiles.get(CurrentUser.id());
    }

    @PutMapping("/creators/me/ugc-profile")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Crée ou met à jour mon profil UGC ; le tier (NANO à CELEB) est déduit des vues moyennes")
    public UgcProfileView updateProfile(@Valid @RequestBody UgcProfileUpdate request) {
        return profiles.upsert(CurrentUser.id(), request);
    }

    @GetMapping("/ugc/taxonomy")
    @Operation(summary = "Catégories et étiquettes (style, ton, format, personnalité) disponibles")
    public TaxonomyView taxonomy() {
        return taxonomy.taxonomy();
    }

    @GetMapping("/ugc/offers")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mes offres de campagne (envoyées), avec le brief, le prix et l'échéance")
    public PageResponse<OfferView> myOffers(@RequestParam(required = false) CreatorCampaignStatus status, @ParameterObject Pageable pageable) {
        return offers.myOffers(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/ugc/offers/{id}")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Une de mes offres de campagne (id = créateur de campagne) ; 404 si ce n'est pas la mienne ou si elle n'est pas envoyée")
    public OfferView myOffer(@PathVariable UUID id) {
        return offers.myOffer(CurrentUser.actor(), id);
    }

    @PostMapping("/ugc/offers/{id}/accept")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Accepte l'offre de campagne (id = créateur de campagne)")
    public OfferView accept(@PathVariable UUID id) {
        return offers.accept(CurrentUser.actor(), id);
    }

    @PostMapping("/ugc/offers/{id}/decline")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Refuse l'offre : un remplaçant de Brand Fit proche est proposé dans la limite du budget restant")
    public OfferView decline(@PathVariable UUID id) {
        return offers.decline(CurrentUser.actor(), id);
    }
}
