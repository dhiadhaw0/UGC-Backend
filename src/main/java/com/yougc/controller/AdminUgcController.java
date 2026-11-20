package com.yougc.controller;

import com.yougc.dto.PaymentDtos.RefundView;
import com.yougc.dto.UgcDtos.RemoveCreatorRequest;
import com.yougc.security.CurrentUser;
import com.yougc.service.CampaignPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Actions d'administration sur les campagnes UGC. */
@RestController
@RequestMapping("/api/v1/admin/ugc")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminUgcController {

    private final CampaignPaymentService payments;

    public AdminUgcController(CampaignPaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/campaign-creators/{id}/refund")
    @Operation(summary = "Retire un créateur après l'activation et rembourse sa part à la marque (total, sans frais) — Idempotency-Key obligatoire")
    public RefundView removeCreator(@PathVariable UUID id, @Valid @RequestBody RemoveCreatorRequest request,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return payments.removeCreator(CurrentUser.actor(), id, request.reason(), idempotencyKey);
    }
}
