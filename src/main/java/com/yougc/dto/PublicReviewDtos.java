package com.yougc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Avis publics : visibles sur le profil d'un créateur ou d'une marque, avec la réponse éventuelle. */
public final class PublicReviewDtos {

    private PublicReviewDtos() {
    }

    /**
     * @param reviewerName nom public de l'auteur (société pour une marque, nom d'affichage pour un créateur)
     * @param canReply     le serveur décide : l'appelant est la personne évaluée et n'a pas encore répondu
     */
    public record PublicReviewView(UUID id, int rating, String comment, String reviewerName, Instant createdAt,
                                   String reply, Instant repliedAt, boolean canReply) {
    }

    /** POST /reviews/{id}/reply : une seule réponse par avis, définitive. */
    public record ReviewReplyRequest(@NotBlank @Size(max = 1000) String reply) {
    }
}
