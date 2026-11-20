package com.yougc.dto;

import com.yougc.enums.DeliverableType;
import com.yougc.enums.DeliveryStatus;
import com.yougc.enums.MediaType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DeliveryDtos {

    private DeliveryDtos() {
    }

    public record DeliveryFileRequest(@NotBlank @Size(max = 500) String storageKey, @NotNull DeliverableType fileType) {
    }

    /** POST /bookings/{id}/deliveries : enregistre les fichiers déjà envoyés par URL pré-signée et soumet la livraison. */
    public record SubmitDeliveryRequest(@NotEmpty @Size(max = 20) List<@Valid @NotNull DeliveryFileRequest> files) {
    }

    public record RevisionRequest(@NotBlank @Size(max = 2000) String comment) {
    }

    /** {@code fileUrl} : URL de téléchargement pré-signée (quelques minutes), présente seulement si {@code scanStatus} = CLEAN. */
    public record DeliveryFileView(UUID id, String fileUrl, DeliverableType fileType, MediaType mediaType,
                                   long sizeBytes, Instant uploadedAt, com.yougc.enums.FileScanStatus scanStatus) {
    }

    public record DeliveryView(UUID id, UUID bookingId, UUID creatorId, DeliveryStatus status, Instant submittedAt,
                               Instant reviewedAt, String reviewComment, int revisionCount, int maxRevisions,
                               List<DeliveryFileView> files) {
    }
}
