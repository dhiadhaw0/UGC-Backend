package com.yougc.controller;

import com.yougc.dto.OnboardingDtos.OnboardingChecklist;
import com.yougc.security.CurrentUser;
import com.yougc.service.OnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Accueil guidé des nouveaux comptes. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "onboarding")
public class OnboardingController {

    private final OnboardingService onboarding;

    public OnboardingController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    @GetMapping("/onboarding")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Checklist d'accueil du compte courant (étapes faites ou à faire, calculées par le serveur)")
    public OnboardingChecklist onboardingChecklist() {
        return onboarding.checklist(CurrentUser.actor());
    }
}
