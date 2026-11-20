package com.yougc.service;

import com.yougc.dto.ModerationDtos.AdminReportView;
import com.yougc.dto.ModerationDtos.ReportView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.ContentReport;
import com.yougc.entity.Message;
import com.yougc.enums.MessageType;
import com.yougc.enums.ModerationAction;
import com.yougc.enums.NotificationType;
import com.yougc.enums.ReportReason;
import com.yougc.enums.ReportStatus;
import com.yougc.enums.ReportTargetType;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.ContentReportRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Modération de contenu : un utilisateur signale un message de ses conversations ou un élément de portfolio ; un
 * administrateur rejette le signalement ou retire le contenu. Toute décision est inscrite dans {@code audit_logs} ; le
 * propriétaire du contenu et le signalant sont prévenus. Le contenu retiré n'est jamais supprimé physiquement.
 */
@Service
public class ModerationService {

    private final ContentReportRepository reports;
    private final ChatService chat;
    private final PortfolioService portfolio;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public ModerationService(ContentReportRepository reports, ChatService chat, PortfolioService portfolio,
                             NotificationService notifications, AuditService audit, Clock clock) {
        this.reports = reports;
        this.chat = chat;
        this.portfolio = portfolio;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ signalement (tout utilisateur connecté)

    @Transactional
    public ReportView report(UUID reporterUserId, ReportTargetType type, UUID targetId, ReportReason reason, String details) {
        UUID owner = ownerOf(reporterUserId, type, targetId, true);
        if (owner != null && owner.equals(reporterUserId)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "OWN_CONTENT", "You cannot report your own content");
        }
        if (reports.existsByReporterIdAndTargetTypeAndTargetIdAndStatus(reporterUserId, type, targetId, ReportStatus.OPEN)) {
            throw new ConflictException("ALREADY_REPORTED", "You already reported this content: a moderator will review it");
        }
        ContentReport saved = reports.save(new ContentReport(reporterUserId, type, targetId, reason, details));
        return new ReportView(saved.getId(), type, targetId, reason, saved.getStatus(), saved.getCreatedAt());
    }

    /**
     * Propriétaire du contenu signalé. Pour un signalement, vérifie que le signalant peut voir le contenu : un message d'une
     * conversation dont il n'est pas membre est introuvable (404), comme pour la lecture.
     */
    private UUID ownerOf(UUID userId, ReportTargetType type, UUID targetId, boolean asReporter) {
        return switch (type) {
            case MESSAGE -> {
                Message m = chat.messageOf(targetId);
                if (asReporter) {
                    if (!chat.isParticipant(userId, m.getConversationId())) {
                        throw new ResourceNotFoundException("message", targetId);
                    }
                    if (m.getMessageType() == MessageType.SYSTEM) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_REPORTABLE", "System messages cannot be reported");
                    }
                    if (m.isHidden()) {
                        throw new ConflictException("ALREADY_REMOVED", "This message was already removed by a moderator");
                    }
                }
                yield m.getSenderId();
            }
            case PORTFOLIO_ITEM -> portfolio.userIdOfItem(targetId);
        };
    }

    @Transactional(readOnly = true)
    public List<ReportView> mine(UUID userId) {
        return reports.findByReporterIdOrderByCreatedAtAsc(userId).stream()
                .map(r -> new ReportView(r.getId(), r.getTargetType(), r.getTargetId(), r.getReason(), r.getStatus(), r.getCreatedAt()))
                .toList();
    }

    // ------------------------------------------------------------------ administration

    @Transactional(readOnly = true)
    public PageResponse<AdminReportView> list(ReportStatus status, Pageable pageable) {
        org.springframework.data.domain.Page<ContentReport> page = status == null ? reports.findAll(pageable) : reports.findByStatus(status, pageable);
        // aperçus des contenus signalés : une requête par type, pas une par ligne
        Map<UUID, String> messagePreviews = chat.previews(page.getContent().stream()
                .filter(r -> r.getTargetType() == ReportTargetType.MESSAGE).map(ContentReport::getTargetId).toList());
        Map<UUID, String> itemTitles = portfolio.titles(page.getContent().stream()
                .filter(r -> r.getTargetType() == ReportTargetType.PORTFOLIO_ITEM).map(ContentReport::getTargetId).toList());
        return PageResponse.from(page, r -> new AdminReportView(r.getId(), r.getReporterId(), r.getTargetType(), r.getTargetId(),
                r.getReason(), r.getDetails(), r.getStatus(),
                (r.getTargetType() == ReportTargetType.MESSAGE ? messagePreviews : itemTitles).get(r.getTargetId()),
                r.getResolvedBy(), r.getResolutionNote(), r.getResolvedAt(), r.getCreatedAt()));
    }

    /**
     * Décision sur un signalement ouvert. DISMISS : rien n'est retiré. REMOVE_CONTENT : le message est masqué (ou l'élément de
     * portfolio retiré du profil) et tous les signalements ouverts sur ce contenu sont clos avec lui.
     */
    @Transactional
    public AdminReportView resolve(UUID moderatorId, UUID reportId, ModerationAction action, String note) {
        ContentReport report = reports.findById(reportId).orElseThrow(() -> new ResourceNotFoundException("report", reportId));
        if (report.getStatus() != ReportStatus.OPEN) {
            throw new ConflictException("REPORT_ALREADY_RESOLVED", "This report was already " + report.getStatus());
        }
        if (action == ModerationAction.REMOVE_CONTENT && (note == null || note.isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "note is required to remove a content (the owner is told why)");
        }
        var now = clock.instant();
        if (action == ModerationAction.DISMISS) {
            report.resolve(ReportStatus.DISMISSED, moderatorId, note, now);
            audit.record(moderatorId, "REPORT_DISMISSED", "content_report", reportId, Map.of("status", "OPEN"), Map.of("status", "DISMISSED"));
            notifications.notify(report.getReporterId(), NotificationType.REPORT_RESOLVED, "", Map.of("reportId", reportId.toString(), "outcome", "DISMISSED"));
        } else {
            UUID owner = removeContent(moderatorId, report, note);
            for (ContentReport other : reports.findByTargetTypeAndTargetIdAndStatus(report.getTargetType(), report.getTargetId(), ReportStatus.OPEN)) {
                other.resolve(ReportStatus.ACTIONED, moderatorId, note, now);
                notifications.notify(other.getReporterId(), NotificationType.REPORT_RESOLVED, "", Map.of("reportId", other.getId().toString(), "outcome", "ACTIONED"));
            }
            audit.record(moderatorId, "CONTENT_REMOVED", "content_report", reportId, Map.of("status", "OPEN"),
                    Map.of("status", "ACTIONED", "targetType", report.getTargetType().name(), "targetId", report.getTargetId().toString()));
            if (owner != null) {
                notifications.notify(owner, NotificationType.CONTENT_REMOVED, note, Map.of("targetType", report.getTargetType().name()));
            }
        }
        return view(report);
    }

    private UUID removeContent(UUID moderatorId, ContentReport report, String note) {
        return switch (report.getTargetType()) {
            case MESSAGE -> {
                Message m = chat.hideMessage(report.getTargetId(), moderatorId, note);
                yield m.getSenderId();
            }
            case PORTFOLIO_ITEM -> portfolio.removeByModeration(report.getTargetId());
        };
    }

    private AdminReportView view(ContentReport r) {
        Map<UUID, String> preview = new HashMap<>();
        if (r.getTargetType() == ReportTargetType.MESSAGE) {
            preview.putAll(chat.previews(List.of(r.getTargetId())));
        } else {
            preview.putAll(portfolio.titles(List.of(r.getTargetId())));
        }
        return new AdminReportView(r.getId(), r.getReporterId(), r.getTargetType(), r.getTargetId(), r.getReason(), r.getDetails(),
                r.getStatus(), preview.get(r.getTargetId()), r.getResolvedBy(), r.getResolutionNote(), r.getResolvedAt(), r.getCreatedAt());
    }

    /** Pour les tests et les tableaux de bord : nombre de signalements ouverts. */
    @Transactional(readOnly = true)
    public long openCount() {
        return reports.countByStatus(ReportStatus.OPEN);
    }
}
