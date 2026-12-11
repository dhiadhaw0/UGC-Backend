package com.yougc.controller;

import com.yougc.dto.CreatorEnrichmentDtos.CaseStudyRequest;
import com.yougc.dto.CreatorEnrichmentDtos.CaseStudyView;
import com.yougc.dto.CreatorEnrichmentDtos.CertificationRequest;
import com.yougc.dto.CreatorEnrichmentDtos.CertificationView;
import com.yougc.dto.CreatorEnrichmentDtos.CreatorEnrichmentView;
import com.yougc.dto.CreatorEnrichmentDtos.EnrichmentUpdate;
import com.yougc.security.CurrentUser;
import com.yougc.service.CreatorEnrichmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/creators")
@Tag(name = "creator enrichment")
public class CreatorEnrichmentController {

    private final CreatorEnrichmentService enrichment;

    public CreatorEnrichmentController(CreatorEnrichmentService enrichment) {
        this.enrichment = enrichment;
    }

    @GetMapping("/{creatorId}/enrichment")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Profil enrichi d'un créateur (compétences, langues, certifications, études de cas) "
            + "avec taux de réussite, temps de réponse et badges calculés par le serveur ; profil visible seulement")
    public CreatorEnrichmentView creatorEnrichment(@PathVariable UUID creatorId) {
        return enrichment.view(CurrentUser.actor(), creatorId);
    }

    @PutMapping("/me/enrichment")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Remplace compétences, langues, secteurs, vidéo de présentation et délai habituel")
    public CreatorEnrichmentView updateEnrichment(@Valid @RequestBody EnrichmentUpdate request) {
        return enrichment.update(CurrentUser.actor().userId(), request);
    }

    @PostMapping("/me/certifications")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ajoute une certification (10 au plus ; 422 CERTIFICATION_LIMIT_REACHED ensuite)")
    public CertificationView addCertification(@Valid @RequestBody CertificationRequest request) {
        return enrichment.addCertification(CurrentUser.actor().userId(), request);
    }

    @DeleteMapping("/me/certifications/{certificationId}")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire une de mes certifications (404 si elle n'est pas à moi)")
    public void deleteCertification(@PathVariable UUID certificationId) {
        enrichment.deleteCertification(CurrentUser.actor().userId(), certificationId);
    }

    @PostMapping("/me/case-studies")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ajoute une étude de cas (10 au plus ; 422 CASE_STUDY_LIMIT_REACHED ensuite)")
    public CaseStudyView addCaseStudy(@Valid @RequestBody CaseStudyRequest request) {
        return enrichment.addCaseStudy(CurrentUser.actor().userId(), request);
    }

    @PutMapping("/me/case-studies/{caseStudyId}")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Modifie une de mes études de cas (404 si elle n'est pas à moi)")
    public CaseStudyView updateCaseStudy(@PathVariable UUID caseStudyId, @Valid @RequestBody CaseStudyRequest request) {
        return enrichment.updateCaseStudy(CurrentUser.actor().userId(), caseStudyId, request);
    }

    @DeleteMapping("/me/case-studies/{caseStudyId}")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire une de mes études de cas (404 si elle n'est pas à moi)")
    public void deleteCaseStudy(@PathVariable UUID caseStudyId) {
        enrichment.deleteCaseStudy(CurrentUser.actor().userId(), caseStudyId);
    }
}
