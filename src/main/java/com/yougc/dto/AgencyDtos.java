package com.yougc.dto;

import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.enums.AgencyMemberStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Mode agence : profil, membres, parts de revenus et versements reçus. Les parts sont en points de base (10 000 = 100 %). */
public final class AgencyDtos {

    private AgencyDtos() {
    }

    public record AgencyCreateRequest(@NotBlank @Size(max = 120) String name, @Size(max = 2000) String description) {
    }

    /** {@code accountManagerCreatorId} : un membre actif ; absent = pas de responsable de compte. */
    public record AgencyUpdateRequest(@NotBlank @Size(max = 120) String name, @Size(max = 2000) String description,
                                      UUID accountManagerCreatorId) {
    }

    public record AgencyInviteRequest(@NotNull UUID creatorId) {
    }

    public record AgencyShareRequest(@NotNull UUID creatorId, @Min(0) @Max(10_000) int shareBps) {
    }

    /** Remplace toutes les parts d'un coup : un montant par membre actif, somme exactement 10 000. */
    public record AgencySharesRequest(@NotEmpty @Valid List<AgencyShareRequest> shares) {
    }

    public record AgencyMemberView(UUID memberId, MarketplaceCreatorView creator, AgencyMemberStatus status, int shareBps,
                                   boolean owner, boolean accountManager, Instant joinedAt) {
    }

    /** Vue de l'agence pour ses membres : parts comprises. */
    public record AgencyView(UUID id, String name, String description, UUID ownerCreatorId, UUID accountManagerCreatorId,
                             boolean ownedByMe, int myShareBps, List<AgencyMemberView> members, Instant createdAt) {
    }

    /** Vue publique : pas de pourcentage, seulement qui compose l'agence. */
    public record AgencyPublicView(UUID id, String name, String description, MarketplaceCreatorView owner,
                                   MarketplaceCreatorView accountManager, List<MarketplaceCreatorView> members) {
    }

    public record AgencyInvitationView(UUID id, UUID agencyId, String agencyName, MarketplaceCreatorView owner, Instant invitedAt) {
    }

    /** Ce qu'un membre a reçu d'une part libérée : brut, commission de la plateforme, retenue à la source et net versé. */
    public record AgencyPayoutView(UUID id, UUID bookingId, BigDecimal gross, BigDecimal platformFee,
                                   BigDecimal withholdingAmount, BigDecimal net,
                                   String currency, Instant releasedAt, Instant createdAt) {
    }
}
