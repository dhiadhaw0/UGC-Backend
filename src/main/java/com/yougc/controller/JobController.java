package com.yougc.controller;

import com.yougc.dto.MarketplaceDtos.ApplicationView;
import com.yougc.dto.MarketplaceDtos.ApplyRequest;
import com.yougc.dto.MarketplaceDtos.JobRequest;
import com.yougc.dto.MarketplaceDtos.JobView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.ApplicationStatus;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.JobStatus;
import com.yougc.enums.ProductionCategory;
import com.yougc.security.CurrentUser;
import com.yougc.service.JobService;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Missions ouvertes et candidatures. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "jobs")
public class JobController {

    private final JobService jobs;

    public JobController(JobService jobs) {
        this.jobs = jobs;
    }

    @PostMapping("/jobs")
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Publie une mission ouverte aux candidatures des créateurs vérifiés")
    public JobView createJob(@Valid @RequestBody JobRequest request) {
        return jobs.create(CurrentUser.actor(), request);
    }

    @GetMapping("/jobs")
    @PreAuthorize("hasAnyRole('CREATOR', 'ADMIN')")
    @Operation(summary = "Missions ouvertes (filtres : rôle, catégorie, texte, budget maximum au moins égal)")
    public PageResponse<JobView> searchJobs(@RequestParam(required = false) CreativeRole role,
                                            @RequestParam(required = false) ProductionCategory category,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) BigDecimal minBudget,
                                            @ParameterObject Pageable pageable) {
        return jobs.search(CurrentUser.actor(), role, category, q, minBudget, pageable);
    }

    @GetMapping("/jobs/mine")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Mes missions (marque), avec le nombre de candidatures")
    public PageResponse<JobView> myJobs(@RequestParam(required = false) JobStatus status, @ParameterObject Pageable pageable) {
        return jobs.mine(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/jobs/{id}")
    @Operation(summary = "Détail d'une mission : la marque propriétaire, un créateur (mission ouverte ou déjà candidat) ou l'admin")
    public JobView getJob(@PathVariable UUID id) {
        return jobs.get(CurrentUser.actor(), id);
    }

    @PutMapping("/jobs/{id}")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Modifie une mission ouverte ou fermée")
    public JobView updateJob(@PathVariable UUID id, @Valid @RequestBody JobRequest request) {
        return jobs.update(CurrentUser.actor(), id, request);
    }

    @PostMapping("/jobs/{id}/close")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Ferme les candidatures (on peut encore retenir un candidat déjà reçu)")
    public JobView closeJob(@PathVariable UUID id) {
        return jobs.close(CurrentUser.actor(), id);
    }

    @PostMapping("/jobs/{id}/reopen")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Rouvre les candidatures d'une mission fermée")
    public JobView reopenJob(@PathVariable UUID id) {
        return jobs.reopen(CurrentUser.actor(), id);
    }

    @PostMapping("/jobs/{id}/cancel")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Annule la mission : les candidatures en cours sont refusées")
    public JobView cancelJob(@PathVariable UUID id) {
        return jobs.cancel(CurrentUser.actor(), id);
    }

    @PostMapping("/jobs/{id}/applications")
    @PreAuthorize("hasRole('CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Postule à une mission avec un prix, un délai et un message (créateur vérifié)")
    public ApplicationView applyToJob(@PathVariable UUID id, @Valid @RequestBody ApplyRequest request) {
        return jobs.apply(CurrentUser.actor(), id, request);
    }

    @GetMapping("/jobs/{id}/applications")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Candidatures reçues par une de mes missions")
    public List<ApplicationView> listJobApplications(@PathVariable UUID id) {
        return jobs.applicationsOf(CurrentUser.actor(), id);
    }

    @GetMapping("/creators/me/job-applications")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mes candidatures (créateur), avec le titre et l'état de la mission")
    public PageResponse<ApplicationView> myJobApplications(@RequestParam(required = false) ApplicationStatus status,
                                                           @ParameterObject Pageable pageable) {
        return jobs.mineAsCreator(CurrentUser.actor(), status, pageable);
    }

    @PostMapping("/job-applications/{id}/withdraw")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Retire ma candidature")
    public ApplicationView withdrawJobApplication(@PathVariable UUID id) {
        return jobs.withdraw(CurrentUser.actor(), id);
    }

    @PostMapping("/job-applications/{id}/shortlist")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Présélectionne une candidature")
    public ApplicationView shortlistJobApplication(@PathVariable UUID id) {
        return jobs.shortlist(CurrentUser.actor(), id);
    }

    @PostMapping("/job-applications/{id}/reject")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Refuse une candidature (le créateur est prévenu)")
    public ApplicationView rejectJobApplication(@PathVariable UUID id) {
        return jobs.reject(CurrentUser.actor(), id);
    }

    @PostMapping("/job-applications/{id}/accept")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Retient une candidature : crée la réservation directe, ferme la mission, refuse les autres "
            + "(en-tête Idempotency-Key obligatoire)")
    public ApplicationView acceptJobApplication(@PathVariable UUID id,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return jobs.accept(CurrentUser.actor(), id, idempotencyKey);
    }
}
