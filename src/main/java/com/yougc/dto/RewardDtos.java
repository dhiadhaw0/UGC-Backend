package com.yougc.dto;

import com.yougc.enums.ReferralStatus;
import com.yougc.enums.RewardSource;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Codes promo et parrainage de marques (F-4) : des remises de commission, jamais d'argent versé. */
public final class RewardDtos {

    private RewardDtos() {
    }

    /** Création ou modification d'un code (admin). Le code ne change plus après création : seule la valeur de la requête est ignorée. */
    public record PromoCodeRequest(@NotBlank @Size(min = 3, max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
                                   @NotBlank @Size(max = 120) String name,
                                   @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal commissionPercent,
                                   @NotNull @Min(1) @Max(365) Integer durationDays,
                                   Instant validFrom, Instant validUntil,
                                   @Min(1) Integer maxRedemptions, Boolean active) {
    }

    public record PromoCodeView(UUID id, String code, String name, BigDecimal commissionPercent, int durationDays,
                                Instant validFrom, Instant validUntil, Integer maxRedemptions, long redemptions, boolean active) {
    }

    public record PromoRedeemRequest(@NotBlank @Size(max = 40) String code) {
    }

    public record ReferralApplyRequest(@NotBlank @Size(max = 12) String code) {
    }

    /** Une remise accordée : le taux est celui copié à l'octroi ; {@code active} = en cours aujourd'hui. */
    public record RewardGrantView(UUID id, RewardSource source, BigDecimal commissionPercent, Instant startsAt, Instant endsAt,
                                  boolean active) {
    }

    /**
     * Le parrainage vu par la marque. {@code rewardEnabled} = la récompense est configurée (durée &gt; 0) ; les chiffres sont
     * ceux des réglages du serveur.
     */
    public record ReferralSummary(String code, boolean referred, boolean rewardEnabled, BigDecimal rewardPercent, int rewardDays,
                                  long referredCount, long rewardedCount) {
    }

    /** « Offres et parrainage » : le taux appliqué aujourd'hui est calculé par le serveur. */
    public record MyRewardsView(BigDecimal appliedPercent, BigDecimal standardPercent, List<RewardGrantView> grants,
                                ReferralSummary referral) {
    }

    public record ReferralRow(UUID id, String referrerCompany, String referredCompany, ReferralStatus status, Instant createdAt,
                              Instant rewardedAt) {
    }
}
