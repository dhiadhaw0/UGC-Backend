package com.yougc.controller;

import com.yougc.dto.Commands.BrandUpdate;
import com.yougc.dto.Views.BrandView;
import com.yougc.security.CurrentUser;
import com.yougc.service.BrandProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Une marque ne lit et ne modifie que son propre profil : l'identité vient du JWT, jamais d'un id dans l'URL. */
@RestController
@RequestMapping("/api/v1/brands")
@PreAuthorize("hasRole('BRAND')")
@Tag(name = "brand profile")
public class BrandController {

    private final BrandProfileService brands;

    public BrandController(BrandProfileService brands) {
        this.brands = brands;
    }

    @GetMapping("/me")
    @Operation(summary = "Profil de la marque connectée")
    public BrandView me() {
        return brands.getByUserId(CurrentUser.id());
    }

    @PutMapping("/me")
    @Operation(summary = "Met à jour le profil de la marque connectée")
    public BrandView update(@Valid @RequestBody BrandUpdate request) {
        return brands.update(CurrentUser.id(), request);
    }
}
