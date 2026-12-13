package com.yougc.controller;

import com.yougc.dto.AdminCatalogDtos.CampaignSizeRequest;
import com.yougc.dto.AdminCatalogDtos.ProductionTypeRequest;
import com.yougc.dto.AdminCatalogDtos.SettingEntry;
import com.yougc.dto.CatalogViews.CampaignSizeView;
import com.yougc.dto.CatalogViews.ProductionTypeView;
import com.yougc.security.CurrentUser;
import com.yougc.service.AdminCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Catalogue en écriture et lecture des paramètres (rubriques réservées au super administrateur). */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminCatalogController {

    private final AdminCatalogService service;

    public AdminCatalogController(AdminCatalogService service) {
        this.service = service;
    }

    @GetMapping("/settings")
    @Operation(summary = "Paramètres métier avec leur valeur actuelle (l'écriture reste PUT /admin/settings/{key})")
    public List<SettingEntry> listSettings() {
        return service.settings();
    }

    @GetMapping("/production-types")
    @Operation(summary = "Tous les types de production, actifs ou non")
    public List<ProductionTypeView> adminProductionTypes() {
        return service.productionTypes();
    }

    @PostMapping("/production-types")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un type de production (modes de réservation et rôles par défaut compris)")
    public ProductionTypeView createProductionType(@Valid @RequestBody ProductionTypeRequest request) {
        return service.createProductionType(CurrentUser.id(), request);
    }

    @PutMapping("/production-types/{id}")
    @Operation(summary = "Modifie un type de production, ses modes de réservation, ses rôles par défaut ou l'active / désactive")
    public ProductionTypeView updateProductionType(@PathVariable UUID id, @Valid @RequestBody ProductionTypeRequest request) {
        return service.updateProductionType(CurrentUser.id(), id, request);
    }

    @GetMapping("/campaign-sizes")
    @Operation(summary = "Tailles de campagne S / M / L (lecture d'administration)")
    public List<CampaignSizeView> adminCampaignSizes() {
        return service.campaignSizes();
    }

    @PutMapping("/campaign-sizes/{id}")
    @Operation(summary = "Modifie une taille de campagne : budget, volumes de livrables, rôles prédéfinis")
    public CampaignSizeView updateCampaignSize(@PathVariable UUID id, @Valid @RequestBody CampaignSizeRequest request) {
        return service.updateCampaignSize(CurrentUser.id(), id, request);
    }
}
