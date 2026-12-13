package com.yougc.dto;

import com.yougc.enums.TestimonialKind;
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

/** Témoignages de l'accueil public et chiffres de confiance. */
public final class TestimonialDtos {

    private TestimonialDtos() {
    }

    /** Témoignage publié (public) : aucun champ interne. */
    public record TestimonialView(UUID id, TestimonialKind kind, String authorName, String authorLabel, String quote,
                                  String photoUrl, String language) {
    }

    /** Témoignage vu par l'admin, publié ou non. */
    public record TestimonialAdminView(UUID id, String language, TestimonialKind kind, String authorName,
                                       String authorLabel, String quote, String photoUrl, boolean consentConfirmed,
                                       boolean published, int sortOrder, Instant publishedAt, Instant updatedAt) {
    }

    /** Création / modification. La langue ne change plus après création. */
    public record TestimonialRequest(
            @NotBlank @Pattern(regexp = "^(fr|en|ar)$", message = "must be fr, en or ar") String language,
            @NotNull TestimonialKind kind,
            @NotBlank @Size(max = 120) String authorName,
            @Size(max = 160) String authorLabel,
            @NotBlank @Size(max = 500) String quote,
            @Size(max = 500) String photoUrl,
            Boolean consentConfirmed,
            Boolean published,
            @Min(0) @Max(100000) Integer sortOrder) {
    }

    /** Montant par devise (jamais de somme entre devises). */
    public record PublicStatsMoney(String currency, BigDecimal amount) {
    }

    /** Chiffres de confiance de l'accueil. Une valeur nulle ou à zéro est omise : rien n'est inventé ni arrondi vers le haut. */
    public record PublicStatsView(Long verifiedCreators, Long deliveredProjects, List<PublicStatsMoney> securedFunds) {
    }
}
