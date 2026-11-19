package com.yougc.controller;

import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.DeliveryDtos.RevisionRequest;
import com.yougc.dto.UgcDtos.ShippingUpdate;
import com.yougc.dto.UgcDtos.ShippingView;
import com.yougc.dto.UgcDtos.UgcDeliverableRequest;
import com.yougc.dto.UgcDtos.UgcDeliverableView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ShippingService;
import com.yougc.service.StorageService;
import com.yougc.service.UgcDeliveryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Livraison des contenus et logistique d'un créateur de campagne. */
@RestController
@RequestMapping("/api/v1/ugc")
@Tag(name = "ugc")
public class UgcDeliveryController {

    private final UgcDeliveryService deliveries;
    private final ShippingService shipping;

    public UgcDeliveryController(UgcDeliveryService deliveries, ShippingService shipping) {
        this.deliveries = deliveries;
        this.shipping = shipping;
    }

    @PostMapping("/campaign-creators/{id}/uploads/presign")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "URL pré-signée (type et taille contrôlés) pour envoyer un contenu directement dans le stockage")
    public StorageService.PresignedUpload presign(@PathVariable UUID id, @Valid @RequestBody PresignRequest request) {
        return deliveries.presign(CurrentUser.actor(), id, request);
    }

    @PostMapping("/campaign-creators/{id}/deliverables")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Enregistre un contenu DRAFT, FINAL ou RAW déjà envoyé (un nouveau fichier n'est accepté qu'après une révision)")
    public UgcDeliverableView submit(@PathVariable UUID id, @Valid @RequestBody UgcDeliverableRequest request) {
        return deliveries.submit(CurrentUser.actor(), id, request);
    }

    @GetMapping("/campaign-creators/{id}/deliverables")
    @Operation(summary = "Contenus d'un créateur de campagne (les RAW restent cachés à la marque avant le paiement du créateur)")
    public List<UgcDeliverableView> deliverables(@PathVariable UUID id) {
        return deliveries.list(CurrentUser.actor(), id);
    }

    @PostMapping("/deliverables/{id}/approve")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Approuve un contenu ; l'approbation du FINAL libère la part du créateur")
    public UgcDeliverableView approve(@PathVariable UUID id) {
        return deliveries.approve(CurrentUser.actor(), id);
    }

    @PostMapping("/deliverables/{id}/request-revision")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Demande une révision (plafond max_revisions_per_deliverable, sinon 422 REVISION_LIMIT_REACHED)")
    public UgcDeliverableView requestRevision(@PathVariable UUID id, @Valid @RequestBody RevisionRequest request) {
        return deliveries.requestRevision(CurrentUser.actor(), id, request.comment());
    }

    // ------------------------------------------------------------------ logistique

    @GetMapping("/campaign-creators/{id}/shipping")
    @Operation(summary = "Envoi du produit : statut, suivi ; l'adresse n'est visible que du créateur et de la marque")
    public ShippingView shipping(@PathVariable UUID id) {
        return shipping.get(CurrentUser.actor(), id);
    }

    @PutMapping("/campaign-creators/{id}/shipping")
    @PreAuthorize("hasAnyRole('BRAND', 'CREATOR')")
    @Operation(summary = "Créateur : renseigne son adresse (chiffrée). Marque : renseigne transporteur et suivi (envoi), ou signale DELIVERED / LOST")
    public ShippingView updateShipping(@PathVariable UUID id, @Valid @RequestBody ShippingUpdate request) {
        return shipping.update(CurrentUser.actor(), id, request);
    }

    @PostMapping("/campaign-creators/{id}/shipping/received")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Confirme la réception du produit : le délai de livraison court à partir de ce moment")
    public ShippingView received(@PathVariable UUID id) {
        return shipping.confirmReception(CurrentUser.actor(), id);
    }
}
