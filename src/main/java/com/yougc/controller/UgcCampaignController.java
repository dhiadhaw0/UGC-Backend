package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.PaymentDtos.PayIntentView;
import com.yougc.dto.UgcDtos.BriefUpdate;
import com.yougc.dto.UgcDtos.BriefView;
import com.yougc.dto.UgcDtos.CampaignCreatorView;
import com.yougc.dto.UgcDtos.CampaignDashboardView;
import com.yougc.dto.UgcDtos.CampaignHistoryView;
import com.yougc.dto.UgcDtos.CampaignPaymentView;
import com.yougc.dto.UgcDtos.CampaignRequest;
import com.yougc.dto.UgcDtos.CampaignSummaryView;
import com.yougc.dto.UgcDtos.CampaignView;
import com.yougc.dto.UgcDtos.CancelCampaignRequest;
import com.yougc.dto.UgcDtos.ConfirmShortlistRequest;
import com.yougc.dto.UgcDtos.OffersRequest;
import com.yougc.dto.UgcDtos.OffersView;
import com.yougc.dto.UgcDtos.PlanRequest;
import com.yougc.dto.UgcDtos.PlanView;
import com.yougc.dto.UgcDtos.ShortlistView;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.CampaignPaymentService;
import com.yougc.service.OfferService;
import com.yougc.service.ShortlistService;
import com.yougc.service.UgcBriefService;
import com.yougc.service.UgcCampaignService;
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

import java.util.List;
import java.util.UUID;

/** Campagnes UGC côté marque : assistant, brief, shortlist, offres en masse, dépôt, suivi. */
@RestController
@RequestMapping("/api/v1/ugc/campaigns")
@Tag(name = "ugc")
public class UgcCampaignController {

    private final UgcCampaignService campaigns;
    private final UgcBriefService briefs;
    private final ShortlistService shortlist;
    private final OfferService offers;
    private final CampaignPaymentService payments;

    public UgcCampaignController(UgcCampaignService campaigns, UgcBriefService briefs, ShortlistService shortlist,
                                 OfferService offers, CampaignPaymentService payments) {
        this.campaigns = campaigns;
        this.briefs = briefs;
        this.shortlist = shortlist;
        this.offers = offers;
        this.payments = payments;
    }

    @PostMapping("/estimate")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Assistant : complète nombre de créateurs, budget et reach estimé à partir d'une de ces grandeurs (sans enregistrer)")
    public PlanView estimate(@Valid @RequestBody PlanRequest request) {
        return campaigns.estimate(CurrentUser.actor(), request);
    }

    @PostMapping
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée une campagne (assistant en 7 étapes) en statut SETUP")
    public CampaignView create(@Valid @RequestBody CampaignRequest request) {
        return campaigns.create(CurrentUser.actor(), request);
    }

    @GetMapping
    @Operation(summary = "Mes campagnes (marque) ou toutes (admin), paginées, filtrables par statut")
    public PageResponse<CampaignSummaryView> list(@RequestParam(required = false) CampaignStatus status, @ParameterObject Pageable pageable) {
        return campaigns.list(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail d'une campagne")
    public CampaignView get(@PathVariable UUID id) {
        return campaigns.get(CurrentUser.actor(), id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Modifie les réponses de l'assistant (statut SETUP uniquement)")
    public CampaignView update(@PathVariable UUID id, @Valid @RequestBody CampaignRequest request) {
        return campaigns.update(CurrentUser.actor(), id, request);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('BRAND', 'ADMIN')")
    @Operation(summary = "Annule la campagne (avant COMPLETED) : offres retirées, dépôt remboursé moins les frais de traitement")
    public CampaignView cancel(@PathVariable UUID id, @RequestBody(required = false) @Valid CancelCampaignRequest request) {
        return campaigns.cancel(CurrentUser.actor(), id, request == null ? null : request.reason());
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Historique des changements de statut")
    public List<CampaignHistoryView> history(@PathVariable UUID id) {
        return campaigns.history(CurrentUser.actor(), id);
    }

    // ------------------------------------------------------------------ brief

    @PostMapping("/{id}/brief/generate")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Génère le brief de la campagne à partir de l'assistant (modifiable ensuite)")
    public BriefView generateBrief(@PathVariable UUID id) {
        return briefs.generate(CurrentUser.actor(), id);
    }

    @GetMapping("/{id}/brief")
    @Operation(summary = "Brief de la campagne")
    public BriefView brief(@PathVariable UUID id) {
        return briefs.get(CurrentUser.actor(), id);
    }

    @PutMapping("/{id}/brief")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Écrit ou corrige le brief (avant l'envoi des premières offres)")
    public BriefView updateBrief(@PathVariable UUID id, @Valid @RequestBody BriefUpdate request) {
        return briefs.update(CurrentUser.actor(), id, request);
    }

    // ------------------------------------------------------------------ shortlist et offres

    @GetMapping("/{id}/shortlist")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Shortlist triée par Brand Fit (créateurs vérifiés, disponibles, payables)")
    public ShortlistView shortlist(@PathVariable UUID id, @RequestParam(required = false) Integer limit) {
        return shortlist.shortlist(CurrentUser.actor(), id, limit);
    }

    @PostMapping("/{id}/shortlist/confirm")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Confirme la shortlist (liste de créateurs, ou automatique sans liste) : la campagne passe en MATCHING")
    public List<CampaignCreatorView> confirm(@PathVariable UUID id, @RequestBody(required = false) @Valid ConfirmShortlistRequest request) {
        return shortlist.confirm(CurrentUser.actor(), id, request);
    }

    @PostMapping("/{id}/offers")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Met les offres en file : une tâche les envoie à 50 par minute (bulk_offers_per_minute)")
    public OffersView offers(@PathVariable UUID id, @RequestBody(required = false) @Valid OffersRequest request) {
        return offers.queue(CurrentUser.actor(), id, request);
    }

    @GetMapping("/{id}/creators")
    @Operation(summary = "Créateurs de la campagne avec leur statut, prix et échéance (paginé, filtrable par statut)")
    public PageResponse<CampaignCreatorView> creators(@PathVariable UUID id, @RequestParam(required = false) CreatorCampaignStatus status,
                                                      @ParameterObject Pageable pageable) {
        return campaigns.creators(CurrentUser.actor(), id, status, pageable);
    }

    // ------------------------------------------------------------------ dépôt et suivi

    @PostMapping("/{id}/pay")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Dépôt unique de la marque (PaymentIntent) pour les créateurs qui ont accepté — Idempotency-Key obligatoire")
    public PayIntentView pay(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return payments.startPayment(CurrentUser.actor(), id, idempotencyKey);
    }

    @GetMapping("/{id}/payment")
    @Operation(summary = "Dépôt de la campagne : statut, séquestre restant et une part par créateur")
    public CampaignPaymentView payment(@PathVariable UUID id) {
        return payments.view(CurrentUser.actor(), id);
    }

    @GetMapping("/{id}/dashboard")
    @Operation(summary = "Tableau de bord : créateurs par statut, budget engagé, séquestre, reach estimé, envois, progression")
    public CampaignDashboardView dashboard(@PathVariable UUID id) {
        return campaigns.dashboard(CurrentUser.actor(), id);
    }
}
