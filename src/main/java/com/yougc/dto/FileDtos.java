package com.yougc.dto;

import com.yougc.enums.FilePurpose;
import com.yougc.enums.FileScanStatus;

import java.time.Instant;
import java.util.UUID;

public final class FileDtos {

    private FileDtos() {
    }

    /** Fichier vu par l'administration (jamais d'URL : l'objet peut être infecté). */
    public record FileView(UUID id, UUID ownerId, String storageKey, String mimeType, long sizeBytes, FilePurpose purpose,
                           FileScanStatus scanStatus, String scanSignature, int scanAttempts, Instant scannedAt, Instant createdAt) {
    }
}
