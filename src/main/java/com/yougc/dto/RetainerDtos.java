package com.yougc.dto;

import com.yougc.enums.RetainerStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Engagement mensuel : un forfait convenu, une réservation à payer par mois (aucun prélèvement automatique). */
public final class RetainerDtos {

    private RetainerDtos() {
    }

    public record RetainerProposeRequest(@NotNull UUID creatorId, @NotBlank @Size(max = 140) String title,
                                         @Size(max = 2000) String description,
                                         @NotNull @DecimalMin(value = "0.001") BigDecimal monthlyAmount,
                                         @Min(1) @Max(365) Integer deliveryDays, @NotNull LocalDate startDate,
                                         LocalDate endDate) {
    }

    public record RetainerEndRequest(@Size(max = 300) String reason) {
    }

    /** Une mensualité : la réservation créée pour ce mois (à payer par la marque, séquestre habituel). */
    public record RetainerCycleView(LocalDate dueOn, UUID bookingId) {
    }

    /**
     * @param nextCycleOn jour où la prochaine réservation sera créée ; {@code null} tant que l'engagement n'est pas actif
     * @param cycles      les mensualités déjà créées, de la plus récente à la plus ancienne
     */
    public record RetainerView(UUID id, UUID brandId, String brandName, UUID creatorId, String creatorName, String title,
                               String description, BigDecimal monthlyAmount, String currency, Integer deliveryDays,
                               LocalDate startDate, LocalDate endDate, RetainerStatus status, LocalDate nextCycleOn,
                               String endedReason, Instant createdAt, List<RetainerCycleView> cycles) {
    }
}
