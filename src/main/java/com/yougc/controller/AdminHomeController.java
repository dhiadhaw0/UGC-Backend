package com.yougc.controller;

import com.yougc.dto.AdminHomeDtos.AdminHomeView;
import com.yougc.security.CurrentUser;
import com.yougc.service.AdminHomeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Accueil de l'administrateur connecté, adapté à son rôle (lecture seule). */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "admin-home")
public class AdminHomeController {

    private final AdminHomeService home;

    public AdminHomeController(AdminHomeService home) {
        this.home = home;
    }

    @GetMapping("/home")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Accueil de l'administrateur : alertes (SUPER), finance, modération ou support selon son rôle, et courbes de croissance")
    public AdminHomeView adminHome() {
        return home.of(CurrentUser.id());
    }
}
