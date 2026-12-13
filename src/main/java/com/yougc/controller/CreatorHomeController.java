package com.yougc.controller;

import com.yougc.dto.CreatorHomeDtos.CreatorHomeView;
import com.yougc.security.CurrentUser;
import com.yougc.service.CreatorHomeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Compléments de l'accueil du créateur connecté (lecture seule). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "creator-home")
public class CreatorHomeController {

    private final CreatorHomeService home;

    public CreatorHomeController(CreatorHomeService home) {
        this.home = home;
    }

    @GetMapping("/creators/me/home")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Accueil du créateur : marques ayant consulté son profil (anonyme, au-dessus d'un seuil) et délai habituel de validation")
    public CreatorHomeView creatorHome() {
        return home.of(CurrentUser.id());
    }
}
