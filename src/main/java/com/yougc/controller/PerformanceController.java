package com.yougc.controller;

import com.yougc.dto.PerformanceDtos.BrandPerformanceView;
import com.yougc.dto.PerformanceDtos.CreatorPerformanceView;
import com.yougc.security.CurrentUser;
import com.yougc.service.PerformanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tableaux de bord de performance (lecture seule) de la marque et du créateur connectés. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "performance")
public class PerformanceController {

    private final PerformanceService performance;

    public PerformanceController(PerformanceService performance) {
        this.performance = performance;
    }

    @GetMapping("/brands/me/performance")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Performance de la marque : dépenses, historique mensuel, avis et comparaison des campagnes UGC (ROI, CPM, engagement)")
    public BrandPerformanceView brandPerformance() {
        return performance.ofBrand(CurrentUser.id());
    }

    @GetMapping("/creators/me/performance")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Performance du créateur : missions, gains nets par mois, avis et résultats de ses contenus de campagne")
    public CreatorPerformanceView creatorPerformance() {
        return performance.ofCreator(CurrentUser.id());
    }
}
