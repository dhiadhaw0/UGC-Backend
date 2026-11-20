package com.yougc.dto;

import com.yougc.enums.ModerationAction;
import com.yougc.enums.ReportReason;
import com.yougc.enums.ReportStatus;
import com.yougc.enums.ReportTargetType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO de la modération de contenu. */
public final class ModerationDtos {

    private ModerationDtos() {
    }

    /** POST /reports : signaler un message de ses conversations ou un élément de portfolio. */
    public record ReportRequest(@NotNull ReportTargetType targetType, @NotNull UUID targetId, @NotNull ReportReason reason,
                                @Size(max = 1000) String details) {
    }

    /** Vu par le signalant. */
    public record ReportView(UUID id, ReportTargetType targetType, UUID targetId, ReportReason reason, ReportStatus status,
                             Instant createdAt) {
    }

    /** POST /admin/reports/{id}/resolve : {@code note} est obligatoire pour retirer un contenu. */
    public record ResolveReportRequest(@NotNull ModerationAction action, @Size(max = 1000) String note) {
    }

    /** Vu par l'administration, avec un aperçu du contenu signalé (null si le contenu n'existe plus). */
    public record AdminReportView(UUID id, UUID reporterId, ReportTargetType targetType, UUID targetId, ReportReason reason,
                                  String details, ReportStatus status, String contentPreview, UUID resolvedBy,
                                  String resolutionNote, Instant resolvedAt, Instant createdAt) {
    }
}
