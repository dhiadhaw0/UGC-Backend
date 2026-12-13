package com.yougc.controller;

import com.yougc.dto.BrandHomeDtos.BrandHomeView;
import com.yougc.security.CurrentUser;
import com.yougc.service.BrandHomeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Synthèse de l'accueil de la marque connectée (lecture seule). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "brand-home")
public class BrandHomeController {

    private final BrandHomeService home;

    public BrandHomeController(BrandHomeService home) {
        this.home = home;
    }

    @GetMapping("/brands/me/home")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Accueil de la marque : ce qui l'attend, prochaine échéance, fonds en séquestre, campagne en cours et meilleur contenu")
    public BrandHomeView brandHome() {
        return home.of(CurrentUser.id());
    }
}
