package com.yougc.controller;

import com.yougc.dto.PaymentDtos.PayIntentView;
import com.yougc.dto.PaymentDtos.PaymentView;
import com.yougc.dto.PaymentDtos.RefundRequest;
import com.yougc.dto.PaymentDtos.RefundView;
import com.yougc.security.CurrentUser;
import com.yougc.service.EscrowService;
import com.yougc.service.PaymentService;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings/{bookingId}")
@Tag(name = "payment")
public class PaymentController {

    private final PaymentService payments;
    private final EscrowService escrow;

    public PaymentController(PaymentService payments, EscrowService escrow) {
        this.payments = payments;
        this.escrow = escrow;
    }

    @PostMapping("/pay")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Crée le PaymentIntent Stripe (une fois tous les membres acceptés) et renvoie le client_secret — Idempotency-Key obligatoire")
    public PayIntentView pay(@PathVariable UUID bookingId,
                             @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return payments.startPayment(CurrentUser.actor(), bookingId, idempotencyKey);
    }

    @GetMapping("/payment")
    @Operation(summary = "Paiement du booking : statut, séquestre restant, parts (un créateur ne voit que la sienne)")
    public PaymentView payment(@PathVariable UUID bookingId) {
        return payments.view(CurrentUser.actor(), bookingId);
    }

    @PostMapping("/refund")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Remboursement total (sans montant) ou partiel de ce qui reste en séquestre — Idempotency-Key obligatoire")
    public RefundView refund(@PathVariable UUID bookingId,
                             @RequestBody(required = false) @Valid RefundRequest request,
                             @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return escrow.refund(CurrentUser.actor(), bookingId, request == null ? null : request.amount(),
                request == null ? null : request.reason(), idempotencyKey);
    }
}
