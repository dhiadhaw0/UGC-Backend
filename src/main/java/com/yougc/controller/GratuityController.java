package com.yougc.controller;

import com.yougc.dto.GratuityDtos.GratuityCreateRequest;
import com.yougc.dto.GratuityDtos.GratuityPayView;
import com.yougc.dto.GratuityDtos.GratuityView;
import com.yougc.security.CurrentUser;
import com.yougc.service.GratuityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Gratuities", description = "Pourboires et bonus pour une réservation terminée")
public class GratuityController {

    private final GratuityService gratuities;

    public GratuityController(GratuityService gratuities) {
        this.gratuities = gratuities;
    }

    @PostMapping("/bookings/{bookingId}/gratuities")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Crée un pourboire ou un bonus pour un créateur d'une réservation terminée et renvoie le client_secret — Idempotency-Key obligatoire")
    public GratuityPayView payGratuity(@PathVariable UUID bookingId, @Valid @RequestBody GratuityCreateRequest request,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return gratuities.start(CurrentUser.actor(), bookingId, request, idempotencyKey);
    }

    @GetMapping("/bookings/{bookingId}/gratuities")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Les pourboires et bonus d'une réservation (la marque les voit tous, un créateur seulement les siens)")
    public List<GratuityView> bookingGratuities(@PathVariable UUID bookingId) {
        return gratuities.ofBooking(CurrentUser.actor(), bookingId);
    }

    @GetMapping("/gratuities/{gratuityId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Un pourboire ou un bonus : statut du paiement (PAID quand il est versé) ; 404 pour un tiers")
    public GratuityView gratuity(@PathVariable UUID gratuityId) {
        return gratuities.get(CurrentUser.actor(), gratuityId);
    }
}
