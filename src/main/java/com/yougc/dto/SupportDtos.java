package com.yougc.dto;

import com.yougc.enums.SupportCategory;
import com.yougc.enums.SupportStatus;
import com.yougc.enums.UserType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Support : tickets, fil de messages avec l'équipe et demandes de médiation. */
public final class SupportDtos {

    private SupportDtos() {
    }

    /** Ouverture d'un ticket. {@code bookingId} : obligatoire pour une médiation, facultatif sinon. */
    public record SupportTicketRequest(
            @NotNull SupportCategory category,
            @NotBlank @Size(max = 160) String subject,
            @NotBlank @Size(max = 4000) String body,
            UUID bookingId) {
    }

    public record SupportReplyRequest(@NotBlank @Size(max = 4000) String body) {
    }

    /** Ligne de liste. {@code requesterEmail} et {@code requesterType} ne sont fournis qu'à l'équipe. */
    public record SupportTicketSummary(UUID id, SupportCategory category, SupportStatus status, String subject, UUID bookingId,
                                       Instant createdAt, Instant lastMessageAt, Instant lastStaffReplyAt,
                                       String requesterEmail, UserType requesterType) {
    }

    /** {@code mine} : le message est le mien ; {@code staff} : il vient de l'équipe. */
    public record SupportMessageView(UUID id, String body, boolean staff, boolean mine, Instant createdAt) {
    }

    public record SupportTicketDetail(SupportTicketSummary ticket, List<SupportMessageView> messages, boolean canReply,
                                      boolean canClose, boolean canReopen) {
    }
}
