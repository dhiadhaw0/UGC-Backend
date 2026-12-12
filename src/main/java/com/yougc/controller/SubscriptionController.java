package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.SubscriptionDtos.BrandSubscriptionRow;
import com.yougc.dto.SubscriptionDtos.MySubscriptionView;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanCreateRequest;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanUpdateRequest;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanView;
import com.yougc.dto.SubscriptionDtos.SubscribeRequest;
import com.yougc.dto.SubscriptionDtos.SubscriptionPayView;
import com.yougc.dto.SubscriptionDtos.SubscriptionView;
import com.yougc.enums.SubscriptionStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.SubscriptionService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Subscriptions", description = "Formules d'abonnement des marques (commission réduite), payées mois par mois")
public class SubscriptionController {

    private final SubscriptionService subscriptions;

    public SubscriptionController(SubscriptionService subscriptions) {
        this.subscriptions = subscriptions;
    }

    @GetMapping("/subscription-plans")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Les formules proposées aux marques (actives seulement) : prix mensuel et taux de commission appliqué")
    public List<SubscriptionPlanView> offeredPlans() {
        return subscriptions.activePlans();
    }

    @GetMapping("/brands/me/subscription")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Ma formule en cours, la période déjà payée d'avance et le taux de commission réellement appliqué (comparé au taux standard)")
    public MySubscriptionView mySubscription() {
        return subscriptions.mine(CurrentUser.actor());
    }

    @PostMapping("/brands/me/subscription")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Souscrit ou renouvelle une formule pour un mois et renvoie le client_secret — Idempotency-Key obligatoire")
    public SubscriptionPayView subscribeToPlan(@Valid @RequestBody SubscribeRequest request,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return subscriptions.subscribe(CurrentUser.actor(), request.planId(), idempotencyKey);
    }

    @GetMapping("/subscriptions/{subscriptionId}")
    @PreAuthorize("hasAnyRole('BRAND','ADMIN')")
    @Operation(summary = "Une période d'abonnement : statut (ACTIVE quand le paiement est reçu) ; 404 pour une autre marque")
    public SubscriptionView subscriptionPeriod(@PathVariable UUID subscriptionId) {
        return subscriptions.get(CurrentUser.actor(), subscriptionId);
    }

    @GetMapping("/admin/subscription-plans")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Toutes les formules, y compris désactivées")
    public List<SubscriptionPlanView> adminPlans() {
        return subscriptions.allPlans(CurrentUser.actor());
    }

    @PostMapping("/admin/subscription-plans")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Crée une formule (code unique, prix mensuel, taux de commission appliqué aux paiements de la marque abonnée)")
    public SubscriptionPlanView createSubscriptionPlan(@Valid @RequestBody SubscriptionPlanCreateRequest request) {
        return subscriptions.createPlan(CurrentUser.actor(), request);
    }

    @PutMapping("/admin/subscription-plans/{planId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Modifie ou désactive une formule ; les périodes déjà payées gardent leur prix et leur taux")
    public SubscriptionPlanView updateSubscriptionPlan(@PathVariable UUID planId, @Valid @RequestBody SubscriptionPlanUpdateRequest request) {
        return subscriptions.updatePlan(CurrentUser.actor(), planId, request);
    }

    @GetMapping("/admin/brand-subscriptions")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Les abonnements des marques, du plus récent au plus ancien (filtre par statut)")
    public PageResponse<BrandSubscriptionRow> brandSubscriptions(@RequestParam(required = false) SubscriptionStatus status,
                                                                  @ParameterObject Pageable pageable) {
        return subscriptions.adminList(CurrentUser.actor(), status, pageable);
    }
}
