package com.yougc.controller;

import com.yougc.dto.PaymentDtos.OnboardingLinkView;
import com.yougc.dto.PaymentDtos.PayoutAccountView;
import com.yougc.security.CurrentUser;
import com.yougc.service.PayoutAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/creators/me/payout-account")
@PreAuthorize("hasRole('CREATOR')")
@Tag(name = "payout account")
public class PayoutAccountController {

    private final PayoutAccountService payouts;

    public PayoutAccountController(PayoutAccountService payouts) {
        this.payouts = payouts;
    }

    @PostMapping
    @Operation(summary = "Crée le compte Stripe Connect si besoin et renvoie un lien d'onboarding (KYC) à ouvrir")
    public OnboardingLinkView startOnboarding() {
        return payouts.startOnboarding(CurrentUser.id());
    }

    @GetMapping
    @Operation(summary = "État du compte de paiement (rafraîchi depuis Stripe) : sans payoutsEnabled, le créateur ne peut pas être invité")
    public PayoutAccountView status() {
        return payouts.status(CurrentUser.id());
    }
}
