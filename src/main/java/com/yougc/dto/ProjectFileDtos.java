package com.yougc.dto;

import com.yougc.enums.FileScanStatus;
import com.yougc.enums.MediaType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Fichiers partagés versionnés d'un projet, et commentaires sur une version. */
public final class ProjectFileDtos {

    private ProjectFileDtos() {
    }

    /** Un fichier et sa version courante. {@code downloadUrl} n'existe que si l'analyse antivirus a conclu « sain ». */
    public record ProjectFileView(UUID id, String name, int currentVersion, int versionCount, UUID currentVersionId,
                                  MediaType mediaType, long sizeBytes, FileScanStatus scanStatus, String downloadUrl,
                                  String uploadedByName, int openCommentCount, boolean canDelete, Instant updatedAt) {
    }

    public record ProjectFileVersionView(UUID id, int versionNumber, MediaType mediaType, String mimeType, long sizeBytes,
                                         FileScanStatus scanStatus, String downloadUrl, String note,
                                         String uploadedByName, String uploadedByRole, int commentCount,
                                         int openCommentCount, boolean canDelete, Instant createdAt) {
    }

    /** {@code timecodeMs} : position dans la vidéo ou le son (millisecondes), absente pour une image ou un document. */
    public record FileCommentView(UUID id, UUID versionId, String message, Integer timecodeMs, Integer pageNumber,
                                  Integer pinX, Integer pinY, boolean resolved, boolean canDelete, String authorName,
                                  String authorRole, Instant createdAt, Instant resolvedAt) {
    }

    /** POST /bookings/{id}/project/files : nouveau fichier (version 1) à partir d'un envoi pré-signé. */
    public record ProjectFileRequest(
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Size(max = 500) String storageKey,
            @Size(max = 500) String note) {
    }

    /** POST …/files/{id}/versions : nouvelle version d'un fichier existant. */
    public record ProjectFileVersionRequest(
            @NotBlank @Size(max = 500) String storageKey,
            @Size(max = 500) String note) {
    }

    public record FileCommentRequest(
            @NotBlank @Size(max = 1000) String message,
            @Min(0) Integer timecodeMs,
            @Min(1) @Max(10000) Integer pageNumber,
            @Min(0) @Max(1000) Integer pinX,
            @Min(0) @Max(1000) Integer pinY) {
    }
}
