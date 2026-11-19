package com.yougc.controller;

import com.yougc.dto.CatalogViews.CampaignSizeView;
import com.yougc.dto.CatalogViews.ProductionTypeView;
import com.yougc.dto.CatalogViews.RateRangeView;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProductionCategory;
import com.yougc.service.CatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Référentiel en lecture seule, accessible à tout utilisateur authentifié. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "catalog")
public class CatalogController {

    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/production-types")
    @Operation(summary = "Types de production actifs (filtrables par catégorie) avec modes de réservation et rôles par défaut")
    public List<ProductionTypeView> productionTypes(@RequestParam(required = false) ProductionCategory category) {
        return catalog.listProductionTypes(category);
    }

    @GetMapping("/production-types/{id}")
    @Operation(summary = "Détail d'un type de production")
    public ProductionTypeView productionType(@PathVariable UUID id) {
        return catalog.getProductionType(id);
    }

    @GetMapping("/campaign-sizes")
    @Operation(summary = "Tailles de campagne S / M / L : budget, volumes de livrables et rôles prédéfinis")
    public List<CampaignSizeView> campaignSizes() {
        return catalog.listCampaignSizes();
    }

    @GetMapping("/rate-ranges")
    @Operation(summary = "Fourchettes de tarifs par rôle et par palier (filtrables)")
    public List<RateRangeView> rateRanges(@RequestParam(required = false) CreativeRole role,
                                          @RequestParam(required = false) BudgetTier budgetTier) {
        return catalog.listRateRanges(role, budgetTier);
    }
}
