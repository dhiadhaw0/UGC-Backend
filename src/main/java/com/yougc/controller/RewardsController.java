package com.yougc.controller;

import com.yougc.dto.RewardDtos.MyRewardsView;
import com.yougc.dto.RewardDtos.PromoCodeRequest;
import com.yougc.dto.RewardDtos.PromoCodeView;
import com.yougc.dto.RewardDtos.PromoRedeemRequest;
import com.yougc.dto.RewardDtos.ReferralApplyRequest;
import com.yougc.dto.RewardDtos.ReferralRow;
import com.yougc.security.CurrentUser;
import com.yougc.service.RewardsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Codes promo et parrainage : des remises de commission financées par la plateforme (aucun argent versé). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "rewards")
public class RewardsController {

    private final RewardsService rewards;

    public RewardsController(RewardsService rewards) {
        this.rewards = rewards;
    }

    @GetMapping("/brands/me/rewards")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Mes avantages : taux de commission appliqué aujourd'hui, remises accordées, mon code de parrainage")
    public MyRewardsView myRewards() {
        return rewards.mine(CurrentUser.actor());
    }

    @PostMapping("/brands/me/promo-codes/redeem")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Active un code promo (remise de commission pour une durée) ; un code ne sert qu'une fois par marque")
    public MyRewardsView redeemPromoCode(@Valid @RequestBody PromoRedeemRequest request) {
        return rewards.redeem(CurrentUser.actor(), request.code());
    }

    @PostMapping("/brands/me/referral/apply")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Déclare mon parrain avec son code, avant mon premier paiement ; une seule fois, jamais avec mon propre code")
    public MyRewardsView applyReferralCode(@Valid @RequestBody ReferralApplyRequest request) {
        return rewards.applyReferral(CurrentUser.actor(), request.code());
    }

    @GetMapping("/admin/promo-codes")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tous les codes promo, avec leur nombre d'utilisations")
    public List<PromoCodeView> adminPromoCodes() {
        return rewards.promoCodes(CurrentUser.actor());
    }

    @PostMapping("/admin/promo-codes")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Crée un code promo (409 PROMO_CODE_TAKEN si le code existe)")
    public PromoCodeView createPromoCode(@Valid @RequestBody PromoCodeRequest request) {
        return rewards.createPromo(CurrentUser.actor(), request);
    }

    @PutMapping("/admin/promo-codes/{promoId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Modifie ou désactive un code (jamais le code lui-même) ; les remises déjà accordées gardent leur taux")
    public PromoCodeView updatePromoCode(@PathVariable UUID promoId, @Valid @RequestBody PromoCodeRequest request) {
        return rewards.updatePromo(CurrentUser.actor(), promoId, request);
    }

    @GetMapping("/admin/referrals")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Les 100 derniers parrainages (parrain, filleul, récompensé ou non)")
    public List<ReferralRow> adminReferrals() {
        return rewards.referrals(CurrentUser.actor());
    }
}
