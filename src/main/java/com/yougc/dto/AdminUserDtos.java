package com.yougc.dto;

import com.yougc.enums.AccountStatus;
import com.yougc.enums.AdminRole;
import com.yougc.enums.UserType;
import com.yougc.enums.VerificationStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Gestion et modération des comptes (back-office) : lecture, suspension, rôles d'administration, vérification par lot. */
public final class AdminUserDtos {

    private AdminUserDtos() {
    }

    /** GET /admin/me : qui je suis dans le back-office et les rubriques que mon rôle ouvre. */
    public record AdminSelfView(UUID userId, String email, AdminRole role, List<String> sections) {
    }

    /** Une ligne de la liste des comptes. {@code displayName} = nom d'affichage du créateur, société de la marque ou nom du compte. */
    public record AdminUserRow(UUID id, String email, UserType userType, AccountStatus status, String displayName,
                               AdminRole adminRole, boolean emailVerified, Instant lastLoginAt, Instant createdAt) {
    }

    /** Une ligne de l'historique d'état d'un compte (jamais modifiée). */
    public record UserStatusEntry(UUID id, AccountStatus fromStatus, AccountStatus toStatus, String reason,
                                  UUID actorId, String actorEmail, Instant createdAt) {
    }

    public record AdminUserDetail(UUID id, String email, UserType userType, AccountStatus status, String displayName,
                                  String firstName, String lastName, String phone, AdminRole adminRole,
                                  boolean emailVerified, Instant lastLoginAt, Instant createdAt,
                                  UUID creatorId, VerificationStatus verificationStatus, UUID brandId,
                                  List<UserStatusEntry> history) {
    }

    public record SuspendUserRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record ReactivateUserRequest(@Size(max = 1000) String reason) {
    }

    public record ChangeAdminRoleRequest(@NotNull AdminRole role) {
    }

    public record CreateAdministratorRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Pattern(regexp = AuthDtos.PASSWORD_REGEX, message = AuthDtos.PASSWORD_MESSAGE) String password,
            @Size(max = 100) String firstName,
            @Size(max = 100) String lastName,
            @NotNull AdminRole role) {
    }

    /** POST /admin/creators/verify-batch : une même décision pour 1 à 50 créateurs. */
    public record BatchVerifyCreatorsRequest(
            @NotEmpty @Size(max = 50) List<@NotNull UUID> creatorIds,
            @NotNull VerificationStatus decision,
            @Size(max = 1000) String reason) {
    }

    /** Résultat d'un créateur du lot : {@code ok} ou le {@code code} d'erreur du serveur (les autres sont traités quand même). */
    public record BatchVerifyOutcome(UUID creatorId, boolean ok, String code, VerificationStatus status) {
    }

    public record BatchVerifyCreatorsResult(int succeeded, int failed, List<BatchVerifyOutcome> results) {
    }
}
