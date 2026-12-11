package com.yougc.dto;

import com.yougc.enums.ContractStatus;
import com.yougc.enums.UsageScope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Contrats de cession des droits d'utilisation d'un projet, et leurs modèles. */
public final class ContractDtos {

    private ContractDtos() {
    }

    public record ContractSignatureView(String role, String signedName, Instant signedAt) {
    }

    public record ContractSummaryView(UUID id, UUID creatorId, String creatorName, String title, ContractStatus status,
                                      int version, boolean signedByBrand, boolean signedByCreator, Instant proposedAt,
                                      Instant createdAt) {
    }

    /** Contrat complet : texte, conditions, signatures et empreinte du contenu signé. */
    public record ContractView(UUID id, UUID bookingId, UUID creatorId, String creatorName, UUID templateId, String language,
                               String title, String body, Set<UsageScope> usageScopes, List<String> territoryCodes,
                               boolean worldwide, boolean perpetual, Integer usageMonths, int exclusivityMonths,
                               String exclusivityNote, BigDecimal fee, String currency, ContractStatus status, int version,
                               String contentHash, Instant proposedAt, String declineReason, Instant declinedAt,
                               List<ContractSignatureView> signatures, Instant createdAt) {
    }

    /** Conditions du contrat. Sans pays : le monde entier. Sans durée limitée : {@code perpetual} vrai. */
    public record ContractTerms(
            @NotEmpty @Size(max = 7) Set<UsageScope> usageScopes,
            @Size(max = 30) List<@Pattern(regexp = "^[A-Z]{2}$", message = "must be a 2-letter upper-case ISO country code") String> territoryCodes,
            boolean perpetual,
            @Min(1) @Max(600) Integer usageMonths,
            @NotNull @Min(0) @Max(120) Integer exclusivityMonths,
            @Size(max = 300) String exclusivityNote) {
    }

    /** POST …/contracts : un brouillon pour un créateur de l'équipe, à partir d'un modèle. */
    public record ContractCreateRequest(@NotNull UUID creatorId, @NotNull UUID templateId, @NotNull @Valid ContractTerms terms) {
    }

    /** Signature de la marque (en proposant) ou du créateur : nom saisi et acceptation explicite. */
    public record ContractSignRequest(@NotBlank @Size(max = 160) String signedName, @NotNull Boolean accepted) {
    }

    public record ContractDeclineRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record ContractTemplateView(UUID id, String code, String language, String title, String body, boolean active) {
    }

    /** Administration des modèles : les variables inconnues sont refusées (422 TEMPLATE_UNKNOWN_VARIABLE). */
    public record ContractTemplateRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z_]+$", message = "upper-case letters and underscores only") String code,
            @NotBlank @Pattern(regexp = "^(fr|en)$", message = "fr or en") String language,
            @NotBlank @Size(max = 160) String title,
            @NotBlank @Size(min = 20, max = 20000) String body,
            boolean active) {
    }
}
