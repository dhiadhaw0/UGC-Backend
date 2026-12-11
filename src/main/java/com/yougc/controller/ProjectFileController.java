package com.yougc.controller;

import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.ProjectFileDtos.FileCommentRequest;
import com.yougc.dto.ProjectFileDtos.FileCommentView;
import com.yougc.dto.ProjectFileDtos.ProjectFileRequest;
import com.yougc.dto.ProjectFileDtos.ProjectFileVersionRequest;
import com.yougc.dto.ProjectFileDtos.ProjectFileVersionView;
import com.yougc.dto.ProjectFileDtos.ProjectFileView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ProjectFileService;
import com.yougc.service.StorageService.PresignedUpload;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Fichiers partagés et versionnés d'un projet, commentaires par version. */
@RestController
@RequestMapping("/api/v1/bookings/{bookingId}/project/files")
@Tag(name = "project files")
public class ProjectFileController {

    private final ProjectFileService service;

    public ProjectFileController(ProjectFileService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Fichiers du projet avec leur version courante (lien de téléchargement seulement si l'analyse antivirus est saine)")
    public List<ProjectFileView> projectFiles(@PathVariable UUID bookingId) {
        return service.list(CurrentUser.actor(), bookingId);
    }

    @PostMapping("/presign")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "URL pré-signée pour envoyer un fichier du projet directement dans le stockage")
    public PresignedUpload presignProjectUpload(@PathVariable UUID bookingId, @Valid @RequestBody PresignRequest request) {
        return service.presign(CurrentUser.actor(), bookingId, request);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un fichier de projet (version 1) ; 409 PROJECT_FILE_NAME_TAKEN si le nom existe : ajouter une version")
    public ProjectFileView createProjectFile(@PathVariable UUID bookingId, @Valid @RequestBody ProjectFileRequest request) {
        return service.create(CurrentUser.actor(), bookingId, request);
    }

    @DeleteMapping("/{fileId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un fichier de projet avec ses versions et commentaires (la marque, ou son auteur)")
    public void deleteProjectFile(@PathVariable UUID bookingId, @PathVariable UUID fileId) {
        service.delete(CurrentUser.actor(), bookingId, fileId);
    }

    @GetMapping("/{fileId}/versions")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Historique des versions d'un fichier, de la plus récente à la plus ancienne")
    public List<ProjectFileVersionView> projectFileVersions(@PathVariable UUID bookingId, @PathVariable UUID fileId) {
        return service.versions(CurrentUser.actor(), bookingId, fileId);
    }

    @PostMapping("/{fileId}/versions")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Dépose une nouvelle version d'un fichier (50 au plus) ; les anciennes restent consultables")
    public ProjectFileVersionView addProjectFileVersion(@PathVariable UUID bookingId, @PathVariable UUID fileId,
                                                        @Valid @RequestBody ProjectFileVersionRequest request) {
        return service.addVersion(CurrentUser.actor(), bookingId, fileId, request);
    }

    @DeleteMapping("/{fileId}/versions/{versionId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime une version et ses commentaires (la marque, ou celui qui l'a déposée) ; 409 LAST_VERSION pour la dernière")
    public void deleteProjectFileVersion(@PathVariable UUID bookingId, @PathVariable UUID fileId, @PathVariable UUID versionId) {
        service.deleteVersion(CurrentUser.actor(), bookingId, fileId, versionId);
    }

    @GetMapping("/{fileId}/versions/{versionId}/comments")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Commentaires d'une version, dans l'ordre de lecture (position dans la vidéo, puis date)")
    public List<FileCommentView> fileVersionComments(@PathVariable UUID bookingId, @PathVariable UUID fileId,
                                                     @PathVariable UUID versionId) {
        return service.comments(CurrentUser.actor(), bookingId, fileId, versionId);
    }

    @PostMapping("/{fileId}/versions/{versionId}/comments")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Commente une version, avec une position : milliseconde d'une vidéo ou d'un son, page d'un PDF, ou point d'une image (une seule ; 422 *_NOT_APPLICABLE sinon)")
    public FileCommentView commentFileVersion(@PathVariable UUID bookingId, @PathVariable UUID fileId,
                                              @PathVariable UUID versionId, @Valid @RequestBody FileCommentRequest request) {
        return service.comment(CurrentUser.actor(), bookingId, fileId, versionId, request);
    }

    @PostMapping("/{fileId}/versions/{versionId}/comments/{commentId}/resolve")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Marque un commentaire comme résolu")
    public FileCommentView resolveFileComment(@PathVariable UUID bookingId, @PathVariable UUID fileId,
                                              @PathVariable UUID versionId, @PathVariable UUID commentId) {
        return service.setResolved(CurrentUser.actor(), bookingId, fileId, versionId, commentId, true);
    }

    @PostMapping("/{fileId}/versions/{versionId}/comments/{commentId}/reopen")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Rouvre un commentaire résolu")
    public FileCommentView reopenFileComment(@PathVariable UUID bookingId, @PathVariable UUID fileId,
                                             @PathVariable UUID versionId, @PathVariable UUID commentId) {
        return service.setResolved(CurrentUser.actor(), bookingId, fileId, versionId, commentId, false);
    }

    @DeleteMapping("/{fileId}/versions/{versionId}/comments/{commentId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un commentaire (la marque, ou son auteur)")
    public void deleteFileComment(@PathVariable UUID bookingId, @PathVariable UUID fileId, @PathVariable UUID versionId,
                                  @PathVariable UUID commentId) {
        service.deleteComment(CurrentUser.actor(), bookingId, fileId, versionId, commentId);
    }
}
