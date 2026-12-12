package com.yougc.dto;

import com.yougc.enums.ContentKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Contenu public : textes légaux, FAQ, ressources et pages par métier. */
public final class ContentDtos {

    private ContentDtos() {
    }

    /** Ligne de liste (sans le corps) : titre, résumé, catégorie. {@code language} = langue réellement servie. */
    public record ContentPageSummary(UUID id, ContentKind kind, String slug, String language, String title, String summary,
                                     String category, int sortOrder, Instant publishedAt) {
    }

    /** Page complète. Un FAQ se lit en liste : {@code body} est la réponse. */
    public record ContentPageView(UUID id, ContentKind kind, String slug, String language, String title, String summary,
                                  String body, String category, int sortOrder, boolean published, Instant publishedAt,
                                  Instant updatedAt) {
    }

    /** Création / modification d'une page (admin). Famille, identifiant et langue ne changent plus après création. */
    public record ContentPageRequest(
            @NotNull ContentKind kind,
            @NotBlank @Size(max = 80) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]*$",
                    message = "letters, digits, '-' and '_' only") String slug,
            @NotBlank @Pattern(regexp = "^(fr|en|ar)$", message = "must be fr, en or ar") String language,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 400) String summary,
            @NotBlank @Size(max = 40000) String body,
            @Size(max = 30) String category,
            @Min(0) @Max(100000) Integer sortOrder,
            Boolean published) {
    }
}
