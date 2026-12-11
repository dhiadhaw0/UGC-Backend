package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.service.ProjectAccess.Ctx;
import com.yougc.dto.ProjectDtos.MilestoneEventView;
import com.yougc.dto.ProjectDtos.MilestoneNoteRequest;
import com.yougc.dto.ProjectDtos.MilestoneRequest;
import com.yougc.dto.ProjectDtos.MilestoneRequiredNoteRequest;
import com.yougc.dto.ProjectDtos.MilestoneView;
import com.yougc.dto.ProjectDtos.ProjectBoardView;
import com.yougc.dto.ProjectDtos.ProjectTaskRequest;
import com.yougc.dto.ProjectDtos.ProjectTaskView;
import com.yougc.entity.Booking;
import com.yougc.entity.BookingMember;
import com.yougc.entity.Creator;
import com.yougc.entity.MilestoneEvent;
import com.yougc.entity.ProjectMilestone;
import com.yougc.entity.ProjectTask;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.enums.MilestoneEventKind;
import com.yougc.enums.MilestoneStatus;
import com.yougc.enums.NotificationType;
import com.yougc.enums.ProjectTaskStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.MilestoneEventRepository;
import com.yougc.repository.ProjectMilestoneRepository;
import com.yougc.repository.ProjectTaskRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tableau de projet d'une réservation. Participants : la marque de la réservation et les créateurs ACCEPTED ; l'admin
 * lit seulement. Le tableau se modifie tant que la réservation n'est ni annulée, ni terminée, ni en litige.
 * Jalon : le créateur soumet, la marque approuve ou demande des changements (message obligatoire) ; un jalon approuvé
 * est verrouillé.
 */
@Service
public class ProjectService {

    static final int MAX_MILESTONES = 30;
    static final int MAX_TASKS = 200;

    private final ProjectAccess access;
    private final ProjectMilestoneRepository milestones;
    private final ProjectTaskRepository tasks;
    private final MilestoneEventRepository events;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final NotificationService notifications;
    private final Clock clock;

    public ProjectService(ProjectAccess access, ProjectMilestoneRepository milestones,
                          ProjectTaskRepository tasks, MilestoneEventRepository events, CreatorRepository creators,
                          BrandProfileService brands, CreatorProfileService creatorProfiles,
                          NotificationService notifications, Clock clock) {
        this.access = access;
        this.milestones = milestones;
        this.tasks = tasks;
        this.events = events;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public ProjectBoardView board(Actor actor, UUID bookingId) {
        Booking booking = access.reader(actor, bookingId);
        List<ProjectMilestone> ms = milestones.board(bookingId);
        List<ProjectTask> ts = tasks.board(bookingId);
        Map<UUID, Long> taskCount = ts.stream().filter(t -> t.getMilestoneId() != null)
                .collect(Collectors.groupingBy(ProjectTask::getMilestoneId, Collectors.counting()));
        Map<UUID, Long> doneCount = ts.stream().filter(t -> t.getMilestoneId() != null && t.getStatus() == ProjectTaskStatus.DONE)
                .collect(Collectors.groupingBy(ProjectTask::getMilestoneId, Collectors.counting()));
        List<MilestoneView> milestoneViews = ms.stream().map(m -> new MilestoneView(m.getId(), m.getTitle(), m.getDescription(),
                m.getDueDate(), m.getStatus(), taskCount.getOrDefault(m.getId(), 0L).intValue(),
                doneCount.getOrDefault(m.getId(), 0L).intValue(), (int) events.countByMilestoneId(m.getId()), m.getCreatedAt())).toList();
        Map<UUID, String> names = creators.findAllById(ts.stream().map(ProjectTask::getAssigneeCreatorId)
                        .filter(java.util.Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Creator::getId, Creator::getDisplayName));
        boolean open = ProjectAccess.isOpen(booking);
        List<ProjectTaskView> taskViews = ts.stream().map(t -> taskView(t, names, canDelete(actor, t, open))).toList();
        return new ProjectBoardView(bookingId, ProjectAccess.isOpen(booking), milestoneViews, taskViews);
    }

    @Transactional(readOnly = true)
    public List<MilestoneEventView> milestoneEvents(Actor actor, UUID bookingId, UUID milestoneId) {
        Booking booking = access.reader(actor, bookingId);
        milestone(bookingId, milestoneId);
        List<MilestoneEvent> list = events.findByMilestoneIdOrderByCreatedAtAscIdAsc(milestoneId);
        UUID brandUserId = brands.userIdOfBrand(booking.getBrandId());
        Map<UUID, String> creatorNames = creators.findByUserIdIn(list.stream().map(MilestoneEvent::getAuthorUserId)
                        .filter(u -> !u.equals(brandUserId)).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Creator::getUserId, Creator::getDisplayName, (a, b) -> a));
        String brandName = brands.nameOfBrand(booking.getBrandId());
        return list.stream().map(e -> {
            boolean fromBrand = e.getAuthorUserId().equals(brandUserId);
            return new MilestoneEventView(e.getId(), e.getKind(), e.getMessage(),
                    fromBrand ? brandName : creatorNames.getOrDefault(e.getAuthorUserId(), ""),
                    fromBrand ? "BRAND" : "CREATOR", e.getCreatedAt());
        }).toList();
    }

    // ------------------------------------------------------------------ jalons

    @Transactional
    public MilestoneView createMilestone(Actor actor, UUID bookingId, MilestoneRequest request) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        if (milestones.countByBookingId(bookingId) >= MAX_MILESTONES) {
            throw new BusinessRuleException("MILESTONE_LIMIT_REACHED", "At most " + MAX_MILESTONES + " milestones per booking");
        }
        ProjectMilestone m = milestones.save(new ProjectMilestone(bookingId, request.title().trim(),
                blankToNull(request.description()), request.dueDate(), actor.userId()));
        return milestoneView(m);
    }

    @Transactional
    public MilestoneView updateMilestone(Actor actor, UUID bookingId, UUID milestoneId, MilestoneRequest request) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireUnlocked(m);
        m.edit(request.title().trim(), blankToNull(request.description()), request.dueDate());
        milestones.flush();
        return milestoneView(m);
    }

    @Transactional
    public void deleteMilestone(Actor actor, UUID bookingId, UUID milestoneId) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireUnlocked(m);
        tasks.findByMilestoneId(milestoneId).forEach(t -> t.edit(null, t.getTitle(), t.getDescription(),
                t.getAssigneeCreatorId(), t.getDueDate()));
        events.findByMilestoneIdOrderByCreatedAtAscIdAsc(milestoneId).forEach(e -> e.markDeleted(clock.instant()));
        m.markDeleted(clock.instant());
    }

    @Transactional
    public MilestoneView startMilestone(Actor actor, UUID bookingId, UUID milestoneId) {
        Ctx ctx = writer(actor, bookingId);
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireStatus(m, MilestoneStatus.PLANNED);
        m.applyStatus(MilestoneStatus.IN_PROGRESS);
        milestones.flush();
        return milestoneView(m);
    }

    /** Un créateur de l'équipe soumet le jalon à la marque (ou le soumet de nouveau après des changements). */
    @Transactional
    public MilestoneView submitMilestone(Actor actor, UUID bookingId, UUID milestoneId, MilestoneNoteRequest note) {
        Ctx ctx = writer(actor, bookingId);
        if (ctx.brand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only a creator of the team submits a milestone");
        }
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireStatus(m, MilestoneStatus.PLANNED, MilestoneStatus.IN_PROGRESS, MilestoneStatus.CHANGES_REQUESTED);
        m.applyStatus(MilestoneStatus.SUBMITTED);
        events.save(new MilestoneEvent(milestoneId, actor.userId(), MilestoneEventKind.SUBMITTED, note(note)));
        milestones.flush();
        notifications.notify(brands.userIdOfBrand(ctx.booking().getBrandId()), NotificationType.MILESTONE_SUBMITTED,
                m.getTitle(), payload(bookingId, milestoneId));
        return milestoneView(m);
    }

    @Transactional
    public MilestoneView approveMilestone(Actor actor, UUID bookingId, UUID milestoneId, MilestoneNoteRequest note) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireStatus(m, MilestoneStatus.SUBMITTED);
        m.applyStatus(MilestoneStatus.APPROVED);
        events.save(new MilestoneEvent(milestoneId, actor.userId(), MilestoneEventKind.APPROVED, note(note)));
        milestones.flush();
        notifyTeam(ctx, NotificationType.MILESTONE_APPROVED, m);
        return milestoneView(m);
    }

    @Transactional
    public MilestoneView requestMilestoneChanges(Actor actor, UUID bookingId, UUID milestoneId, MilestoneRequiredNoteRequest note) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        ProjectMilestone m = milestone(bookingId, milestoneId);
        requireStatus(m, MilestoneStatus.SUBMITTED);
        m.applyStatus(MilestoneStatus.CHANGES_REQUESTED);
        events.save(new MilestoneEvent(milestoneId, actor.userId(), MilestoneEventKind.CHANGES_REQUESTED, note.message().trim()));
        milestones.flush();
        notifyTeam(ctx, NotificationType.MILESTONE_CHANGES_REQUESTED, m);
        return milestoneView(m);
    }

    /** Un commentaire se poste à tout moment, même sur un jalon approuvé, tant que la réservation est ouverte. */
    @Transactional
    public MilestoneEventView commentMilestone(Actor actor, UUID bookingId, UUID milestoneId, MilestoneRequiredNoteRequest note) {
        Ctx ctx = writer(actor, bookingId);
        milestone(bookingId, milestoneId);
        MilestoneEvent e = events.save(new MilestoneEvent(milestoneId, actor.userId(), MilestoneEventKind.COMMENT, note.message().trim()));
        String name = ctx.brand() ? brands.nameOfBrand(ctx.booking().getBrandId())
                : creators.findById(ctx.creatorId()).map(Creator::getDisplayName).orElse("");
        return new MilestoneEventView(e.getId(), e.getKind(), e.getMessage(), name, ctx.brand() ? "BRAND" : "CREATOR", e.getCreatedAt());
    }

    // ------------------------------------------------------------------ tâches

    @Transactional
    public ProjectTaskView createTask(Actor actor, UUID bookingId, ProjectTaskRequest request) {
        Ctx ctx = writer(actor, bookingId);
        if (tasks.countByBookingId(bookingId) >= MAX_TASKS) {
            throw new BusinessRuleException("TASK_LIMIT_REACHED", "At most " + MAX_TASKS + " tasks per booking");
        }
        // un créateur ne crée que ses propres tâches ; la marque assigne à n'importe quel membre de l'équipe
        UUID assignee = ctx.brand() ? request.assigneeCreatorId() : ctx.creatorId();
        validateLinks(bookingId, request.milestoneId(), assignee);
        ProjectTask t = new ProjectTask(bookingId, actor.userId());
        t.edit(request.milestoneId(), request.title().trim(), blankToNull(request.description()), assignee, request.dueDate());
        tasks.save(t);
        if (ctx.brand() && assignee != null) {
            notifyAssignee(assignee, t);
        }
        return taskView(t, actor);
    }

    /** Modification complète d'une tâche : la marque seulement (un créateur change l'état de sa tâche). */
    @Transactional
    public ProjectTaskView updateTask(Actor actor, UUID bookingId, UUID taskId, ProjectTaskRequest request) {
        Ctx ctx = writer(actor, bookingId);
        requireBrand(ctx);
        ProjectTask t = task(bookingId, taskId);
        validateLinks(bookingId, request.milestoneId(), request.assigneeCreatorId());
        UUID before = t.getAssigneeCreatorId();
        t.edit(request.milestoneId(), request.title().trim(), blankToNull(request.description()),
                request.assigneeCreatorId(), request.dueDate());
        tasks.flush();
        if (request.assigneeCreatorId() != null && !request.assigneeCreatorId().equals(before)) {
            notifyAssignee(request.assigneeCreatorId(), t);
        }
        return taskView(t, actor);
    }

    /** La marque, ou le créateur à qui la tâche est assignée (une tâche sans responsable : tout créateur de l'équipe). */
    @Transactional
    public ProjectTaskView setTaskStatus(Actor actor, UUID bookingId, UUID taskId, ProjectTaskStatus status) {
        Ctx ctx = writer(actor, bookingId);
        ProjectTask t = task(bookingId, taskId);
        if (!ctx.brand() && t.getAssigneeCreatorId() != null && !t.getAssigneeCreatorId().equals(ctx.creatorId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "This task is assigned to someone else");
        }
        t.applyStatus(status);
        tasks.flush();
        return taskView(t, actor);
    }

    @Transactional
    public void deleteTask(Actor actor, UUID bookingId, UUID taskId) {
        Ctx ctx = writer(actor, bookingId);
        ProjectTask t = task(bookingId, taskId);
        if (!ctx.brand() && !t.getCreatedBy().equals(actor.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand or the task's author can delete it");
        }
        t.markDeleted(clock.instant());
    }

    // ------------------------------------------------------------------ rappels

    /** Rappelle une fois chaque jalon et chaque tâche dont l'échéance est demain ou passée. Renvoie le nombre de rappels. */
    @Transactional
    public int sendDueReminders() {
        LocalDate limit = LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(1);
        int sent = 0;
        for (ProjectMilestone m : milestones.dueForReminder(limit)) {
            Booking booking = access.reader(adminActor(), m.getBookingId());
            Set<UUID> users = new LinkedHashSet<>();
            users.add(brands.userIdOfBrand(booking.getBrandId()));
            acceptedMembers(booking.getId()).forEach(c -> users.add(creatorProfiles.userIdOfCreator(c.getCreatorId())));
            users.forEach(u -> notifications.notify(u, NotificationType.PROJECT_REMINDER, m.getTitle(), payload(booking.getId(), m.getId())));
            m.markReminded(clock.instant());
            sent += users.size();
        }
        for (ProjectTask t : tasks.dueForReminder(limit)) {
            Booking booking = access.reader(adminActor(), t.getBookingId());
            UUID user = t.getAssigneeCreatorId() != null ? creatorProfiles.userIdOfCreator(t.getAssigneeCreatorId())
                    : brands.userIdOfBrand(booking.getBrandId());
            notifications.notify(user, NotificationType.PROJECT_REMINDER, t.getTitle(), payload(booking.getId(), t.getMilestoneId()));
            t.markReminded(clock.instant());
            sent++;
        }
        return sent;
    }

    // ------------------------------------------------------------------ utilitaires

    private static Actor adminActor() {
        return new Actor(new UUID(0, 0), com.yougc.enums.UserType.ADMIN);
    }

    private Ctx writer(Actor actor, UUID bookingId) {
        return access.writer(actor, bookingId);
    }

    private static void requireBrand(Ctx ctx) {
        if (!ctx.brand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand can do this");
        }
    }

    private static void requireUnlocked(ProjectMilestone m) {
        if (m.getStatus() == MilestoneStatus.APPROVED) {
            throw new ConflictException("MILESTONE_LOCKED", "An approved milestone can no longer be changed");
        }
    }

    private static void requireStatus(ProjectMilestone m, MilestoneStatus... allowed) {
        for (MilestoneStatus s : allowed) {
            if (m.getStatus() == s) {
                return;
            }
        }
        throw new ConflictException("INVALID_MILESTONE_STATE", "This milestone is " + m.getStatus() + ": the action does not apply");
    }

    private ProjectMilestone milestone(UUID bookingId, UUID milestoneId) {
        return milestones.findByIdAndBookingId(milestoneId, bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("milestone", milestoneId));
    }

    private ProjectTask task(UUID bookingId, UUID taskId) {
        return tasks.findByIdAndBookingId(taskId, bookingId).orElseThrow(() -> new ResourceNotFoundException("task", taskId));
    }

    private void validateLinks(UUID bookingId, UUID milestoneId, UUID assigneeCreatorId) {
        if (milestoneId != null) {
            milestone(bookingId, milestoneId);
        }
        if (assigneeCreatorId != null && acceptedMembers(bookingId).stream().noneMatch(m -> m.getCreatorId().equals(assigneeCreatorId))) {
            throw new BusinessRuleException("ASSIGNEE_NOT_IN_TEAM", "A task can only be assigned to an accepted member of the team");
        }
    }

    private List<BookingMember> acceptedMembers(UUID bookingId) {
        return access.acceptedMembers(bookingId);
    }

    private void notifyTeam(Ctx ctx, NotificationType type, ProjectMilestone m) {
        acceptedMembers(ctx.booking().getId()).forEach(member -> notifications.notify(
                creatorProfiles.userIdOfCreator(member.getCreatorId()), type, m.getTitle(),
                payload(ctx.booking().getId(), m.getId())));
    }

    private void notifyAssignee(UUID creatorId, ProjectTask t) {
        notifications.notify(creatorProfiles.userIdOfCreator(creatorId), NotificationType.TASK_ASSIGNED, t.getTitle(),
                payload(t.getBookingId(), t.getMilestoneId()));
    }

    private static Map<String, Object> payload(UUID bookingId, UUID milestoneId) {
        Map<String, Object> data = new HashMap<>();
        data.put("bookingId", bookingId.toString());
        if (milestoneId != null) {
            data.put("milestoneId", milestoneId.toString());
        }
        return data;
    }

    private MilestoneView milestoneView(ProjectMilestone m) {
        List<ProjectTask> ts = tasks.findByMilestoneId(m.getId());
        return new MilestoneView(m.getId(), m.getTitle(), m.getDescription(), m.getDueDate(), m.getStatus(), ts.size(),
                (int) ts.stream().filter(t -> t.getStatus() == ProjectTaskStatus.DONE).count(),
                (int) events.countByMilestoneId(m.getId()), m.getCreatedAt());
    }

    /** La marque, ou l'auteur de la tâche, tant que la réservation est ouverte (l'admin ne modifie rien). */
    private static boolean canDelete(Actor actor, ProjectTask t, boolean open) {
        return open && !actor.isAdmin() && (actor.isBrand() || t.getCreatedBy().equals(actor.userId()));
    }

    private ProjectTaskView taskView(ProjectTask t, Actor actor) {
        Map<UUID, String> names = new HashMap<>();
        if (t.getAssigneeCreatorId() != null) {
            creators.findById(t.getAssigneeCreatorId()).ifPresent(c -> names.put(c.getId(), c.getDisplayName()));
        }
        return taskView(t, names, canDelete(actor, t, true));
    }

    private static ProjectTaskView taskView(ProjectTask t, Map<UUID, String> names, boolean canDelete) {
        return new ProjectTaskView(t.getId(), t.getMilestoneId(), t.getTitle(), t.getDescription(), t.getAssigneeCreatorId(),
                t.getAssigneeCreatorId() == null ? null : names.get(t.getAssigneeCreatorId()), t.getDueDate(), t.getStatus(),
                canDelete, t.getCreatedAt());
    }

    private static String note(MilestoneNoteRequest note) {
        return note == null ? null : blankToNull(note.message());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
