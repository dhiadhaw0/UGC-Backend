package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.ProjectFileDtos.FileCommentRequest;
import com.yougc.dto.ProjectFileDtos.FileCommentView;
import com.yougc.dto.ProjectFileDtos.ProjectFileRequest;
import com.yougc.dto.ProjectFileDtos.ProjectFileVersionRequest;
import com.yougc.dto.ProjectFileDtos.ProjectFileVersionView;
import com.yougc.dto.ProjectFileDtos.ProjectFileView;
import com.yougc.entity.Booking;
import com.yougc.entity.ProjectFile;
import com.yougc.entity.ProjectFileComment;
import com.yougc.entity.ProjectFileVersion;
import com.yougc.enums.FilePurpose;
import com.yougc.enums.FileScanStatus;
import com.yougc.enums.MediaType;
import com.yougc.enums.NotificationType;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.ProjectFileCommentRepository;
import com.yougc.repository.ProjectFileRepository;
import com.yougc.repository.ProjectFileVersionRepository;
import com.yougc.service.ProjectAccess.Ctx;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Fichiers partagés d'un projet. Chaque dépôt est une version immuable (jamais de remplacement) ; le lien de
 * téléchargement n'existe que si l'antivirus a conclu « sain ». Commentaires par version, avec une position
 * facultative pour annoter une vidéo à la seconde. Mêmes droits que le tableau de projet.
 */
@Service
public class ProjectFileService {

    static final int MAX_FILES = 100;
    static final int MAX_VERSIONS = 50;
    static final int MAX_COMMENTS_PER_VERSION = 200;

    private final ProjectAccess access;
    private final ProjectFileRepository files;
    private final ProjectFileVersionRepository versions;
    private final ProjectFileCommentRepository comments;
    private final StorageService storage;
    private final FileService fileService;
    private final NotificationService notifications;
    private final Clock clock;

    public ProjectFileService(ProjectAccess access, ProjectFileRepository files, ProjectFileVersionRepository versions,
                              ProjectFileCommentRepository comments, StorageService storage, FileService fileService,
                              NotificationService notifications, Clock clock) {
        this.access = access;
        this.files = files;
        this.versions = versions;
        this.comments = comments;
        this.storage = storage;
        this.fileService = fileService;
        this.notifications = notifications;
        this.clock = clock;
    }

    private static String keyPrefix(UUID bookingId, UUID userId) {
        return "bookings/" + bookingId + "/project/" + userId + "/";
    }

    // ------------------------------------------------------------------ envoi

    /** URL pré-signée : le type MIME et la taille exacte sont signés ; le fichier va directement dans le stockage. */
    @Transactional(readOnly = true)
    public StorageService.PresignedUpload presign(Actor actor, UUID bookingId, PresignRequest request) {
        access.writer(actor, bookingId);
        storage.validate(request.contentType(), request.sizeBytes());
        return storage.presignUpload(keyPrefix(bookingId, actor.userId()) + UUID.randomUUID() + "."
                + StorageService.extensionOf(request.contentType()), request.contentType(), request.sizeBytes());
    }

    @Transactional
    public ProjectFileView create(Actor actor, UUID bookingId, ProjectFileRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        if (files.countByBookingId(bookingId) >= MAX_FILES) {
            throw new BusinessRuleException("PROJECT_FILE_LIMIT_REACHED", "At most " + MAX_FILES + " files per project");
        }
        String name = request.name().trim();
        if (files.existsByBookingIdAndNameIgnoreCase(bookingId, name)) {
            throw new ConflictException("PROJECT_FILE_NAME_TAKEN", "A file with this name already exists: add a new version of it");
        }
        ProjectFile file = files.save(new ProjectFile(bookingId, name, actor.userId()));
        ProjectFileVersion v = addVersion(actor, bookingId, file, 1, request.storageKey(), request.note());
        notifyOthers(ctx, file);
        return fileView(file, v, 1, 0, actor, ctx.booking());
    }

    @Transactional
    public ProjectFileVersionView addVersion(Actor actor, UUID bookingId, UUID fileId, ProjectFileVersionRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectFile file = file(bookingId, fileId);
        long count = versions.countByFileId(fileId);
        int next = versions.findFirstByFileIdOrderByVersionNumberDesc(fileId).map(ProjectFileVersion::getVersionNumber).orElse(0) + 1;
        if (count >= MAX_VERSIONS) {
            throw new BusinessRuleException("PROJECT_FILE_VERSION_LIMIT_REACHED", "At most " + MAX_VERSIONS + " versions per file");
        }
        ProjectFileVersion v = addVersion(actor, bookingId, file, next, request.storageKey(), request.note());
        notifyOthers(ctx, file);
        return versionView(ctx.booking(), v, Map.of(), Map.of(), fileService.statuses(List.of(v.getStorageKey())),
                access.authorNames(ctx.booking(), List.of(v.getUploadedBy())), canDeleteVersion(actor, ctx.booking(), v));
    }

    private ProjectFileVersion addVersion(Actor actor, UUID bookingId, ProjectFile file, int number, String storageKey, String note) {
        if (!storageKey.startsWith(keyPrefix(bookingId, actor.userId())) || storageKey.contains("..")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FOREIGN_STORAGE_KEY", "This file was not uploaded by you for this project");
        }
        if (versions.existsByStorageKey(storageKey)) {
            throw new ConflictException("FILE_ALREADY_SUBMITTED", "This upload was already registered");
        }
        StorageService.StoredObject object = storage.head(storageKey)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UPLOAD_NOT_FOUND",
                        "No uploaded file found for " + storageKey + "; upload it with the pre-signed URL first"));
        long size = object.sizeBytes() == null ? 0 : object.sizeBytes();
        MediaType mediaType = storage.validate(object.contentType(), size);
        fileService.register(actor.userId(), storageKey, object.contentType(), size, FilePurpose.PROJECT);
        return versions.save(new ProjectFileVersion(file.getId(), number, storageKey, object.contentType(), mediaType, size,
                blankToNull(note), actor.userId()));
    }

    /** Supprime une version (la marque, ou celui qui l'a déposée) ; la dernière version ne se supprime pas : supprimer le fichier. */
    @Transactional
    public void deleteVersion(Actor actor, UUID bookingId, UUID fileId, UUID versionId) {
        Ctx ctx = access.writer(actor, bookingId);
        file(bookingId, fileId);
        ProjectFileVersion v = version(fileId, versionId);
        if (!ctx.brand() && !v.getUploadedBy().equals(actor.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand or the uploader can delete this version");
        }
        if (versions.countByFileId(fileId) <= 1) {
            throw new ConflictException("LAST_VERSION", "This is the only version: delete the file instead");
        }
        comments.findByVersionId(versionId).forEach(c -> c.markDeleted(clock.instant()));
        v.markDeleted(clock.instant());
    }

    @Transactional
    public void delete(Actor actor, UUID bookingId, UUID fileId) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectFile file = file(bookingId, fileId);
        if (!ctx.brand() && !file.getCreatedBy().equals(actor.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand or the file's author can delete it");
        }
        versions.findByFileIdOrderByVersionNumberDesc(fileId).forEach(v -> {
            comments.thread(v.getId()).forEach(c -> c.markDeleted(clock.instant()));
            v.markDeleted(clock.instant());
        });
        file.markDeleted(clock.instant());
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<ProjectFileView> list(Actor actor, UUID bookingId) {
        Booking booking = access.reader(actor, bookingId);
        List<ProjectFile> all = files.findByBookingIdOrderByCreatedAtDesc(bookingId);
        if (all.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<ProjectFileVersion>> byFile = versions
                .findByFileIdInOrderByVersionNumberDesc(all.stream().map(ProjectFile::getId).toList()).stream()
                .collect(Collectors.groupingBy(ProjectFileVersion::getFileId));
        List<UUID> currentIds = byFile.values().stream().map(l -> l.get(0).getId()).toList();
        Map<UUID, Integer> open = counts(comments.openCounts(currentIds));
        Map<String, FileScanStatus> scans = fileService.statuses(byFile.values().stream().map(l -> l.get(0).getStorageKey()).toList());
        Map<UUID, String> names = access.authorNames(booking, byFile.values().stream().map(l -> l.get(0).getUploadedBy()).toList());
        return all.stream().filter(f -> byFile.containsKey(f.getId())).map(f -> {
            List<ProjectFileVersion> vs = byFile.get(f.getId());
            ProjectFileVersion current = vs.get(0);
            FileScanStatus scan = scans.get(current.getStorageKey());
            return new ProjectFileView(f.getId(), f.getName(), current.getVersionNumber(), vs.size(), current.getId(),
                    current.getMediaType(), current.getSizeBytes(), scan, fileService.downloadUrl(current.getStorageKey(), scan),
                    names.getOrDefault(current.getUploadedBy(), ""), open.getOrDefault(current.getId(), 0),
                    canDeleteFile(actor, booking, f), current.getCreatedAt());
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<ProjectFileVersionView> versions(Actor actor, UUID bookingId, UUID fileId) {
        Booking booking = access.reader(actor, bookingId);
        file(bookingId, fileId);
        List<ProjectFileVersion> vs = versions.findByFileIdOrderByVersionNumberDesc(fileId);
        List<UUID> ids = vs.stream().map(ProjectFileVersion::getId).toList();
        Map<UUID, Integer> total = ids.isEmpty() ? Map.of() : counts(comments.totalCounts(ids));
        Map<UUID, Integer> open = ids.isEmpty() ? Map.of() : counts(comments.openCounts(ids));
        Map<String, FileScanStatus> scans = fileService.statuses(vs.stream().map(ProjectFileVersion::getStorageKey).toList());
        Map<UUID, String> names = access.authorNames(booking, vs.stream().map(ProjectFileVersion::getUploadedBy).toList());
        boolean multiple = vs.size() > 1;
        return vs.stream().map(v -> versionView(booking, v, total, open, scans, names,
                multiple && canDeleteVersion(actor, booking, v))).toList();
    }

    // ------------------------------------------------------------------ commentaires

    @Transactional(readOnly = true)
    public List<FileCommentView> comments(Actor actor, UUID bookingId, UUID fileId, UUID versionId) {
        Booking booking = access.reader(actor, bookingId);
        file(bookingId, fileId);
        version(fileId, versionId);
        List<ProjectFileComment> list = comments.thread(versionId);
        Map<UUID, String> names = access.authorNames(booking, list.stream().map(ProjectFileComment::getAuthorUserId).toList());
        return list.stream().map(c -> commentView(booking, c, names, actor)).toList();
    }

    @Transactional
    public FileCommentView comment(Actor actor, UUID bookingId, UUID fileId, UUID versionId, FileCommentRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectFile file = file(bookingId, fileId);
        ProjectFileVersion v = version(fileId, versionId);
        checkPosition(request, v);
        if (comments.countByVersionId(versionId) >= MAX_COMMENTS_PER_VERSION) {
            throw new BusinessRuleException("COMMENT_LIMIT_REACHED", "At most " + MAX_COMMENTS_PER_VERSION + " comments per version");
        }
        ProjectFileComment c = comments.save(new ProjectFileComment(versionId, actor.userId(), request.message().trim(), request.timecodeMs(),
                request.pageNumber(), request.pinX(), request.pinY()));
        // on prévient celui qui a déposé la version, sauf si c'est l'auteur du commentaire
        if (!v.getUploadedBy().equals(actor.userId())) {
            notifications.notify(v.getUploadedBy(), NotificationType.FILE_COMMENT, file.getName(), payload(bookingId, fileId));
        }
        return commentView(ctx.booking(), c, access.authorNames(ctx.booking(), List.of(actor.userId())), actor);
    }

    @Transactional
    public FileCommentView setResolved(Actor actor, UUID bookingId, UUID fileId, UUID versionId, UUID commentId, boolean resolved) {
        Ctx ctx = access.writer(actor, bookingId);
        file(bookingId, fileId);
        version(fileId, versionId);
        ProjectFileComment c = comments.findByIdAndVersionId(commentId, versionId)
                .orElseThrow(() -> new ResourceNotFoundException("comment", commentId));
        if (resolved) {
            c.resolve(actor.userId(), clock.instant());
        } else {
            c.reopen();
        }
        comments.flush();
        return commentView(ctx.booking(), c, access.authorNames(ctx.booking(), List.of(c.getAuthorUserId())), actor);
    }

    @Transactional
    public void deleteComment(Actor actor, UUID bookingId, UUID fileId, UUID versionId, UUID commentId) {
        Ctx ctx = access.writer(actor, bookingId);
        file(bookingId, fileId);
        version(fileId, versionId);
        ProjectFileComment c = comments.findByIdAndVersionId(commentId, versionId)
                .orElseThrow(() -> new ResourceNotFoundException("comment", commentId));
        if (!ctx.brand() && !c.getAuthorUserId().equals(actor.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand or the comment's author can delete it");
        }
        c.markDeleted(clock.instant());
    }

    // ------------------------------------------------------------------ utilitaires

    /**
     * Une seule position par commentaire, et seulement là où elle a un sens : la seconde pour une vidéo ou un son, la page
     * pour un PDF, un point pour une image.
     */
    private static void checkPosition(FileCommentRequest r, ProjectFileVersion v) {
        boolean pin = r.pinX() != null || r.pinY() != null;
        if ((r.pinX() == null) != (r.pinY() == null)) {
            throw new BusinessRuleException("PIN_INCOMPLETE", "A pin needs both pinX and pinY");
        }
        int kinds = (r.timecodeMs() != null ? 1 : 0) + (r.pageNumber() != null ? 1 : 0) + (pin ? 1 : 0);
        if (kinds > 1) {
            throw new BusinessRuleException("ONE_POSITION_ONLY", "A comment has at most one position: a time, a page or a point");
        }
        MediaType type = v.getMediaType();
        if (r.timecodeMs() != null && type != MediaType.VIDEO && type != MediaType.AUDIO) {
            throw new BusinessRuleException("TIMECODE_NOT_APPLICABLE", "Only a video or an audio file can be annotated at a given time");
        }
        if (r.pageNumber() != null && !"application/pdf".equals(v.getMimeType())) {
            throw new BusinessRuleException("PAGE_NOT_APPLICABLE", "Only a PDF can be annotated on a given page");
        }
        if (pin && type != MediaType.IMAGE) {
            throw new BusinessRuleException("PIN_NOT_APPLICABLE", "Only an image can be annotated at a given point");
        }
    }

    private ProjectFile file(UUID bookingId, UUID fileId) {
        return files.findByIdAndBookingId(fileId, bookingId).orElseThrow(() -> new ResourceNotFoundException("file", fileId));
    }

    private ProjectFileVersion version(UUID fileId, UUID versionId) {
        return versions.findByIdAndFileId(versionId, fileId).orElseThrow(() -> new ResourceNotFoundException("version", versionId));
    }

    private void notifyOthers(Ctx ctx, ProjectFile file) {
        access.participantUserIds(ctx.booking()).stream().filter(u -> !u.equals(ctx.actor().userId()))
                .forEach(u -> notifications.notify(u, NotificationType.PROJECT_FILE_UPLOADED, file.getName(),
                        payload(ctx.booking().getId(), file.getId())));
    }

    private static Map<String, Object> payload(UUID bookingId, UUID fileId) {
        Map<String, Object> data = new HashMap<>();
        data.put("bookingId", bookingId.toString());
        data.put("fileId", fileId.toString());
        return data;
    }

    /** La marque, ou l'auteur du fichier, tant que la réservation est ouverte (l'admin ne modifie rien). */
    private static boolean canDeleteFile(Actor actor, Booking booking, ProjectFile f) {
        return ProjectAccess.isOpen(booking) && !actor.isAdmin() && (actor.isBrand() || f.getCreatedBy().equals(actor.userId()));
    }

    private ProjectFileView fileView(ProjectFile f, ProjectFileVersion v, int count, int open, Actor actor, Booking booking) {
        FileScanStatus scan = fileService.statuses(List.of(v.getStorageKey())).get(v.getStorageKey());
        return new ProjectFileView(f.getId(), f.getName(), v.getVersionNumber(), count, v.getId(), v.getMediaType(),
                v.getSizeBytes(), scan, fileService.downloadUrl(v.getStorageKey(), scan), null, open,
                canDeleteFile(actor, booking, f), v.getCreatedAt());
    }

    private static boolean canDeleteVersion(Actor actor, Booking booking, ProjectFileVersion v) {
        return ProjectAccess.isOpen(booking) && !actor.isAdmin() && (actor.isBrand() || v.getUploadedBy().equals(actor.userId()));
    }

    private ProjectFileVersionView versionView(Booking booking, ProjectFileVersion v, Map<UUID, Integer> total,
                                               Map<UUID, Integer> open, Map<String, FileScanStatus> scans,
                                               Map<UUID, String> names, boolean canDelete) {
        FileScanStatus scan = scans.get(v.getStorageKey());
        return new ProjectFileVersionView(v.getId(), v.getVersionNumber(), v.getMediaType(), v.getMimeType(), v.getSizeBytes(),
                scan, fileService.downloadUrl(v.getStorageKey(), scan), v.getNote(), names.getOrDefault(v.getUploadedBy(), ""),
                access.roleOf(booking, v.getUploadedBy()), total.getOrDefault(v.getId(), 0), open.getOrDefault(v.getId(), 0),
                canDelete, v.getCreatedAt());
    }

    private FileCommentView commentView(Booking booking, ProjectFileComment c, Map<UUID, String> names, Actor actor) {
        boolean canDelete = ProjectAccess.isOpen(booking) && !actor.isAdmin()
                && (actor.isBrand() || c.getAuthorUserId().equals(actor.userId()));
        return new FileCommentView(c.getId(), c.getVersionId(), c.getMessage(), c.getTimecodeMs(), c.getPageNumber(), c.getPinX(),
                c.getPinY(), c.isResolved(), canDelete, names.getOrDefault(c.getAuthorUserId(), ""),
                access.roleOf(booking, c.getAuthorUserId()), c.getCreatedAt(), c.getResolvedAt());
    }

    private static Map<UUID, Integer> counts(List<Object[]> rows) {
        Map<UUID, Integer> out = new HashMap<>();
        rows.forEach(r -> out.put((UUID) r[0], ((Long) r[1]).intValue()));
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
