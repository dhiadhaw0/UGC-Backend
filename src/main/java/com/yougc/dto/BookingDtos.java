package com.yougc.dto;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BookingSource;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.MemberInviteStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO des réservations. */
public final class BookingDtos {

    private BookingDtos() {
    }

    /** POST /bookings : à partir d'une équipe choisie OU d'une proposition de campagne choisie (une seule des deux). */
    public record CreateBookingRequest(@NotNull UUID briefId, UUID teamId, UUID campaignProposalId) {
    }

    public record CancelBookingRequest(@Size(max = 1000) String reason) {
    }

    /** {@code rate} est masqué (null) pour un créateur qui regarde le tarif d'un autre membre. */
    public record BookingMemberView(UUID id, UUID creatorId, String displayName, String username, CreativeRole role,
                                    BigDecimal rate, MemberInviteStatus inviteStatus, Instant respondedAt,
                                    Instant expiresAt, UUID replacedByMemberId) {
    }

    public record BookingView(UUID id, UUID briefId, UUID brandId, UUID suggestedTeamId, UUID campaignProposalId,
                              BookingMode bookingMode, BookingStatus status, BigDecimal totalCost, String currency,
                              BigDecimal platformFee, LocalDate shootDate, String shootLocation,
                              List<BookingMemberView> members, List<CreativeRole> unfilledRoles, Instant createdAt,
                              String title, Integer deliveryDays, BookingSource sourceType) {
    }

    public record BookingSummaryView(UUID id, UUID briefId, BookingStatus status, BigDecimal totalCost,
                                     String currency, LocalDate shootDate, String shootLocation, int memberCount,
                                     Instant createdAt, String title, BookingSource sourceType) {
    }

    public record StatusHistoryView(BookingStatus fromStatus, BookingStatus toStatus, UUID changedBy, String reason,
                                    Instant changedAt) {
    }
}
