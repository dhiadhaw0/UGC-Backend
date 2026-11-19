package com.yougc.controller;

import com.yougc.dto.UgcDtos.CampaignInsightsView;
import com.yougc.dto.UgcDtos.InsightRequest;
import com.yougc.dto.UgcDtos.InsightView;
import com.yougc.security.CurrentUser;
import com.yougc.service.AnalyticsService;
import com.yougc.service.CampaignReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Performances des campagnes UGC : saisie des insights, indicateurs et classement, rapports PDF et CSV. */
@RestController
@RequestMapping("/api/v1/ugc")
@Tag(name = "analytics")
public class UgcAnalyticsController {

    private final AnalyticsService analytics;
    private final CampaignReportService reports;

    public UgcAnalyticsController(AnalyticsService analytics, CampaignReportService reports) {
        this.analytics = analytics;
        this.reports = reports;
    }

    @PostMapping("/campaign-creators/{id}/insights")
    @PreAuthorize("hasAnyRole('BRAND', 'CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Saisit les performances d'un contenu publié (vues, likes, commentaires, partages, saves) ; le FINAL doit être approuvé")
    public InsightView record(@PathVariable UUID id, @Valid @RequestBody InsightRequest request) {
        return analytics.record(CurrentUser.actor(), id, request);
    }

    @GetMapping("/campaign-creators/{id}/insights")
    @Operation(summary = "Historique des instantanés d'un contenu (le plus ancien d'abord)")
    public List<InsightView> history(@PathVariable UUID id) {
        return analytics.history(CurrentUser.actor(), id);
    }

    @GetMapping("/campaigns/{id}/insights")
    @PreAuthorize("hasAnyRole('BRAND', 'ADMIN')")
    @Operation(summary = "Indicateurs de campagne (engagement, CPM, valeur média et ROI estimés) et classement des créateurs")
    public CampaignInsightsView insights(@PathVariable UUID id) {
        return analytics.campaignInsights(CurrentUser.actor(), id);
    }

    @GetMapping("/campaigns/{id}/report")
    @PreAuthorize("hasAnyRole('BRAND', 'ADMIN')")
    @Operation(summary = "Rapport de campagne à télécharger : format=pdf ou format=csv")
    public ResponseEntity<byte[]> report(@PathVariable UUID id, @RequestParam String format) {
        CampaignReportService.Report report = reports.report(CurrentUser.actor(), id, CampaignReportService.Format.parse(format));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(report.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(report.filename()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(report.content());
    }
}
