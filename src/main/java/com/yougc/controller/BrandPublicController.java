package com.yougc.controller;

import com.yougc.dto.BrandPublicDtos.BrandPublicView;
import com.yougc.dto.MarketplaceDtos.JobView;
import com.yougc.dto.PageResponse;
import com.yougc.security.CurrentUser;
import com.yougc.service.BrandPublicService;
import com.yougc.service.JobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Page publique d'une marque : identité, chiffres du serveur et historique de ses missions. */
@RestController
@RequestMapping("/api/v1/brands")
@Tag(name = "brand public page")
public class BrandPublicController {

    private final BrandPublicService publicPages;
    private final JobService jobs;

    public BrandPublicController(BrandPublicService publicPages, JobService jobs) {
        this.publicPages = publicPages;
        this.jobs = jobs;
    }

    @GetMapping("/{brandId}/public")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Page publique d'une marque : identité, note, missions publiées et délai moyen de paiement")
    public BrandPublicView brandPublicPage(@PathVariable UUID brandId) {
        return publicPages.view(brandId);
    }

    @GetMapping("/{brandId}/jobs")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Historique public des missions d'une marque (ouvertes et pourvues), de la plus récente à la plus ancienne")
    public PageResponse<JobView> brandPublicJobs(@PathVariable UUID brandId, @ParameterObject Pageable pageable) {
        return jobs.ofBrand(CurrentUser.actor(), brandId, pageable);
    }
}
