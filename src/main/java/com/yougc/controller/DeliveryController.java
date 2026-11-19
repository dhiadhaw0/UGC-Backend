package com.yougc.controller;

import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.DeliveryDtos.DeliveryView;
import com.yougc.dto.DeliveryDtos.RevisionRequest;
import com.yougc.dto.DeliveryDtos.SubmitDeliveryRequest;
import com.yougc.security.CurrentUser;
import com.yougc.service.DeliveryService;
import com.yougc.service.StorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "delivery")
public class DeliveryController {

    private final DeliveryService deliveries;

    public DeliveryController(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @PostMapping("/bookings/{bookingId}/uploads/presign")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "URL pré-signée (type MIME et taille contrôlés) pour envoyer un livrable directement dans le stockage")
    public StorageService.PresignedUpload presign(@PathVariable UUID bookingId, @Valid @RequestBody PresignRequest request) {
        return deliveries.presign(CurrentUser.actor(), bookingId, request);
    }

    @PostMapping("/bookings/{bookingId}/deliveries")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Enregistre les fichiers envoyés et soumet la livraison (passe en revue chez la marque)")
    public DeliveryView submit(@PathVariable UUID bookingId, @Valid @RequestBody SubmitDeliveryRequest request) {
        return deliveries.submit(CurrentUser.actor(), bookingId, request);
    }

    @GetMapping("/bookings/{bookingId}/deliveries")
    @Operation(summary = "Livraisons du booking (un créateur ne voit que la sienne ; les fichiers RAW restent cachés à la marque avant la libération du paiement)")
    public List<DeliveryView> list(@PathVariable UUID bookingId) {
        return deliveries.list(CurrentUser.actor(), bookingId);
    }

    @PostMapping("/deliveries/{id}/approve")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque approuve : la part du créateur est libérée ; le booking passe COMPLETED quand tout est approuvé")
    public DeliveryView approve(@PathVariable UUID id) {
        return deliveries.approve(CurrentUser.actor(), id);
    }

    @PostMapping("/deliveries/{id}/request-revision")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Demande une révision (plafond max_revisions_per_deliverable, sinon 422 REVISION_LIMIT_REACHED)")
    public DeliveryView requestRevision(@PathVariable UUID id, @Valid @RequestBody RevisionRequest request) {
        return deliveries.requestRevision(CurrentUser.actor(), id, request.comment());
    }
}
