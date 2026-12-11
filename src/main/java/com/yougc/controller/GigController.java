package com.yougc.controller;

import com.yougc.dto.MarketplaceDtos.GigOrderView;
import com.yougc.dto.MarketplaceDtos.GigRequest;
import com.yougc.dto.MarketplaceDtos.GigView;
import com.yougc.dto.MarketplaceDtos.OrderGigRequest;
import com.yougc.dto.PageResponse;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.GigStatus;
import com.yougc.enums.ProductionCategory;
import com.yougc.security.CurrentUser;
import com.yougc.service.GigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/** Services au forfait (« gigs ») : catalogue, gestion par le créateur, commande par la marque. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "gigs")
public class GigController {

    private final GigService gigs;

    public GigController(GigService gigs) {
        this.gigs = gigs;
    }

    @PostMapping("/gigs")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un service au forfait (brouillon) avec 1 à 3 formules")
    public GigView createGig(@Valid @RequestBody GigRequest request) {
        return gigs.create(CurrentUser.actor(), request);
    }

    @GetMapping("/gigs")
    @Operation(summary = "Catalogue des services publiés de créateurs vérifiés (filtres : rôle, catégorie, texte, prix maximum, créateur)")
    public PageResponse<GigView> browseGigs(@RequestParam(required = false) CreativeRole role,
                                            @RequestParam(required = false) ProductionCategory category,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) BigDecimal maxPrice,
                                            @RequestParam(required = false) UUID creatorId,
                                            @ParameterObject Pageable pageable) {
        return gigs.browse(role, category, q, maxPrice, creatorId, pageable);
    }

    @GetMapping("/creators/me/gigs")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mes services (créateur), tous statuts")
    public PageResponse<GigView> myGigs(@RequestParam(required = false) GigStatus status, @ParameterObject Pageable pageable) {
        return gigs.mine(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/gigs/{id}")
    @Operation(summary = "Détail d'un service : publié (tous), sinon son auteur ou l'admin")
    public GigView getGig(@PathVariable UUID id) {
        return gigs.get(CurrentUser.actor(), id);
    }

    @PutMapping("/gigs/{id}")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Modifie un service et ses formules")
    public GigView updateGig(@PathVariable UUID id, @Valid @RequestBody GigRequest request) {
        return gigs.update(CurrentUser.actor(), id, request);
    }

    @PostMapping("/gigs/{id}/publish")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Publie (ou republie après une pause) un service : créateur vérifié")
    public GigView publishGig(@PathVariable UUID id) {
        return gigs.publish(CurrentUser.actor(), id);
    }

    @PostMapping("/gigs/{id}/pause")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Met un service en pause : plus de nouvelles commandes")
    public GigView pauseGig(@PathVariable UUID id) {
        return gigs.pause(CurrentUser.actor(), id);
    }

    @PostMapping("/gigs/{id}/archive")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Archive un service (définitif)")
    public GigView archiveGig(@PathVariable UUID id) {
        return gigs.archive(CurrentUser.actor(), id);
    }

    @PostMapping("/gigs/{id}/orders")
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Commande une formule : crée la réservation directe, à payer ensuite (en-tête Idempotency-Key obligatoire)")
    public GigOrderView orderGig(@PathVariable UUID id, @Valid @RequestBody OrderGigRequest request,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return gigs.order(CurrentUser.actor(), id, request, idempotencyKey);
    }
}
