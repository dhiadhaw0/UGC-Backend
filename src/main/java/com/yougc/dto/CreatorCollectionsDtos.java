package com.yougc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Favoris, listes sauvegardées et créateurs récemment vus : données privées de la marque. */
public final class CreatorCollectionsDtos {

    private CreatorCollectionsDtos() {
    }

    /** Ids des créateurs favoris (pour afficher le cœur sans relire chaque profil). */
    public record FavoriteIdsView(List<UUID> creatorIds) {
    }

    public record CreatorListView(UUID id, String name, int memberCount, Instant createdAt) {
    }

    /** POST / PUT /brands/me/creator-lists */
    public record CreatorListRequest(@NotBlank @Size(max = 80) String name) {
    }
}
