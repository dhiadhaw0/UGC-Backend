package com.yougc.controller;

import com.yougc.dto.AdminDtos.AdminPaymentView;
import com.yougc.dto.AdminDtos.AuditLogView;
import com.yougc.dto.AdminDtos.DashboardView;
import com.yougc.dto.AdminDtos.DisputeView;
import com.yougc.dto.AdminDtos.RateRangesUpdate;
import com.yougc.dto.AdminDtos.ResolveDisputeRequest;
import com.yougc.dto.AdminDtos.SettingUpdate;
import com.yougc.dto.AdminDtos.SettingView;
import com.yougc.dto.CatalogViews.RateRangeView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.DisputeStatus;
import com.yougc.enums.PaymentStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.AdminService;
import com.yougc.service.AuditService;
import com.yougc.service.DisputeService;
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

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Back-office : toutes les routes exigent le rôle ADMIN ; les modifications sont inscrites dans audit_logs. */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminController {

    private final AdminService admin;
    private final DisputeService disputes;
    private final AuditService audit;

    public AdminController(AdminService admin, DisputeService disputes, AuditService audit) {
        this.admin = admin;
        this.disputes = disputes;
        this.audit = audit;
    }

    @GetMapping("/payments")
    @Operation(summary = "Paiements de la plateforme (filtre par statut) avec le solde restant en séquestre")
    public PageResponse<AdminPaymentView> payments(@RequestParam(required = false) PaymentStatus status,
                                                   @ParameterObject Pageable pageable) {
        return admin.payments(status, pageable);
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Indicateurs : utilisateurs, bookings, paiements, séquestre, revenus de la plateforme, litiges ouverts")
    public DashboardView dashboard() {
        return admin.dashboard();
    }

    @GetMapping("/disputes")
    @Operation(summary = "Litiges (filtre par statut)")
    public PageResponse<DisputeView> disputes(@RequestParam(required = false) Set<DisputeStatus> status,
                                              @ParameterObject Pageable pageable) {
        return disputes.list(status, pageable);
    }

    @PostMapping("/disputes/{id}/review")
    @Operation(summary = "Prend le litige en charge (OPEN → UNDER_REVIEW)")
    public DisputeView review(@PathVariable UUID id) {
        return disputes.takeUnderReview(CurrentUser.actor(), id);
    }

    @PostMapping("/disputes/{id}/resolve")
    @Operation(summary = "Tranche le litige : BRAND (remboursement), CREATOR (libération) ou SPLIT (partage en %) — audité")
    public DisputeView resolve(@PathVariable UUID id, @Valid @RequestBody ResolveDisputeRequest request) {
        return disputes.resolve(CurrentUser.actor(), id, request);
    }

    @PutMapping("/rate-ranges")
    @Operation(summary = "Met à jour (ou crée) des fourchettes de tarifs par rôle et palier de budget — audité")
    public List<RateRangeView> rateRanges(@Valid @RequestBody RateRangesUpdate request) {
        return admin.updateRateRanges(CurrentUser.id(), request.ranges());
    }

    @PutMapping("/settings/{key}")
    @Operation(summary = "Modifie un paramètre métier de platform_settings (commission, délais, plafond de révisions…) — audité")
    public SettingView setting(@PathVariable String key, @Valid @RequestBody SettingUpdate request) {
        return admin.updateSetting(CurrentUser.id(), key, request.value());
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "Journal d'audit (append-only), filtrable par type et identifiant d'entité")
    public PageResponse<AuditLogView> auditLogs(@RequestParam(required = false) String entityType,
                                                @RequestParam(required = false) UUID entityId,
                                                @ParameterObject Pageable pageable) {
        return audit.list(entityType, entityId, pageable);
    }
}
