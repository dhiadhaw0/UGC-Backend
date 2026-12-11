package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.MeetingDtos.MeetingAttendeeView;
import com.yougc.dto.MeetingDtos.MeetingRequest;
import com.yougc.dto.MeetingDtos.MeetingView;
import com.yougc.entity.Booking;
import com.yougc.entity.MeetingAttendee;
import com.yougc.entity.ProjectMeeting;
import com.yougc.enums.MeetingResponse;
import com.yougc.enums.MeetingStatus;
import com.yougc.enums.NotificationType;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.MeetingAttendeeRepository;
import com.yougc.repository.ProjectMeetingRepository;
import com.yougc.service.ProjectAccess.Ctx;
import com.yougc.util.IcsWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Rendez-vous d'un projet. Participants : la marque (toujours invitée) et les créateurs acceptés que l'organisateur
 * choisit. Un créateur ne voit que les rendez-vous auxquels il est invité. Changer l'horaire redemande la réponse de
 * chacun et ré-arme le rappel (une heure avant).
 */
@Service
public class MeetingService {

    static final int MAX_MEETINGS = 100;
    static final Duration REMINDER_LEAD = Duration.ofHours(1);
    static final Duration MAX_AHEAD = Duration.ofDays(365);

    private final ProjectAccess access;
    private final ProjectMeetingRepository meetings;
    private final MeetingAttendeeRepository attendees;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final NotificationService notifications;
    private final Clock clock;
    private final String videoBaseUrl;

    public MeetingService(ProjectAccess access, ProjectMeetingRepository meetings, MeetingAttendeeRepository attendees,
                          BrandProfileService brands, CreatorProfileService creatorProfiles,
                          NotificationService notifications, Clock clock,
                          @Value("${yougc.meetings.base-url:https://meet.jit.si}") String videoBaseUrl) {
        this.access = access;
        this.meetings = meetings;
        this.attendees = attendees;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.notifications = notifications;
        this.clock = clock;
        this.videoBaseUrl = videoBaseUrl.endsWith("/") ? videoBaseUrl.substring(0, videoBaseUrl.length() - 1) : videoBaseUrl;
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<MeetingView> list(Actor actor, UUID bookingId) {
        Booking booking = access.reader(actor, bookingId);
        List<ProjectMeeting> all = meetings.findByBookingIdOrderByStartsAtAsc(bookingId);
        Map<UUID, List<MeetingAttendee>> byMeeting = attendeesOf(all);
        return all.stream().filter(m -> canSee(actor, byMeeting.get(m.getId())))
                .map(m -> view(booking, m, byMeeting.get(m.getId()), actor)).toList();
    }

    @Transactional(readOnly = true)
    public String ics(Actor actor, UUID bookingId, UUID meetingId) {
        Booking booking = access.reader(actor, bookingId);
        ProjectMeeting m = visible(actor, bookingId, meetingId);
        return IcsWriter.event(m.getId() + "@yougc", m.getTitle(), m.getDescription(), m.getMeetingUrl(), m.getStartsAt(),
                m.endsAt(), m.getStatus() == MeetingStatus.CANCELLED, clock.instant());
    }

    // ------------------------------------------------------------------ écriture

    @Transactional
    public MeetingView create(Actor actor, UUID bookingId, MeetingRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        if (meetings.countByBookingId(bookingId) >= MAX_MEETINGS) {
            throw new BusinessRuleException("MEETING_LIMIT_REACHED", "At most " + MAX_MEETINGS + " meetings per project");
        }
        checkStart(request.startsAt());
        Set<UUID> guests = guestUsers(ctx, request.creatorIds());
        ProjectMeeting m = meetings.save(new ProjectMeeting(bookingId, actor.userId(), request.title().trim(),
                blankToNull(request.description()), request.startsAt(), request.durationMinutes(), urlOf(request.meetingUrl(), null)));
        MeetingAttendee organizer = new MeetingAttendee(m.getId(), actor.userId());
        organizer.respond(MeetingResponse.ACCEPTED, clock.instant());
        attendees.save(organizer);
        guests.forEach(u -> attendees.save(new MeetingAttendee(m.getId(), u)));
        guests.forEach(u -> notifications.notify(u, NotificationType.MEETING_INVITED, m.getTitle(), payload(bookingId, m.getId())));
        return view(ctx.booking(), m, attendees.findByMeetingId(m.getId()), actor);
    }

    @Transactional
    public MeetingView update(Actor actor, UUID bookingId, UUID meetingId, MeetingRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectMeeting m = manageable(ctx, bookingId, meetingId);
        checkStart(request.startsAt());
        Set<UUID> guests = guestUsers(ctx, request.creatorIds(), m.getOrganizerUserId());
        boolean timeChanged = m.reschedule(request.title().trim(), blankToNull(request.description()), request.startsAt(),
                request.durationMinutes(), urlOf(request.meetingUrl(), m.getMeetingUrl()));
        List<MeetingAttendee> current = attendees.findByMeetingId(meetingId);
        Set<UUID> kept = new LinkedHashSet<>();
        for (MeetingAttendee a : current) {
            boolean organizer = a.getUserId().equals(m.getOrganizerUserId());
            if (!organizer && !guests.contains(a.getUserId())) {
                a.markDeleted(clock.instant());
                continue;
            }
            kept.add(a.getUserId());
            if (timeChanged && !organizer) {
                a.respond(MeetingResponse.INVITED, clock.instant());
            }
        }
        for (UUID guest : guests) {
            if (!kept.contains(guest) && !guest.equals(m.getOrganizerUserId())) {
                attendees.save(new MeetingAttendee(meetingId, guest));
                notifications.notify(guest, NotificationType.MEETING_INVITED, m.getTitle(), payload(bookingId, meetingId));
            }
        }
        meetings.flush();
        if (timeChanged) {
            kept.stream().filter(u -> !u.equals(actor.userId()))
                    .forEach(u -> notifications.notify(u, NotificationType.MEETING_UPDATED, m.getTitle(), payload(bookingId, meetingId)));
        }
        return view(ctx.booking(), m, attendees.findByMeetingId(meetingId), actor);
    }

    @Transactional
    public MeetingView cancel(Actor actor, UUID bookingId, UUID meetingId) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectMeeting m = manageable(ctx, bookingId, meetingId);
        m.cancel();
        meetings.flush();
        List<MeetingAttendee> list = attendees.findByMeetingId(meetingId);
        list.stream().map(MeetingAttendee::getUserId).filter(u -> !u.equals(actor.userId()))
                .forEach(u -> notifications.notify(u, NotificationType.MEETING_CANCELLED, m.getTitle(), payload(bookingId, meetingId)));
        return view(ctx.booking(), m, list, actor);
    }

    @Transactional
    public MeetingView respond(Actor actor, UUID bookingId, UUID meetingId, boolean accept) {
        Ctx ctx = access.writer(actor, bookingId);
        ProjectMeeting m = meeting(bookingId, meetingId);
        MeetingAttendee me = attendees.findByMeetingIdAndUserId(meetingId, actor.userId())
                .orElseThrow(() -> new ResourceNotFoundException("meeting", meetingId));
        if (m.getStatus() != MeetingStatus.SCHEDULED) {
            throw new ConflictException("MEETING_CANCELLED", "This meeting is cancelled");
        }
        me.respond(accept ? MeetingResponse.ACCEPTED : MeetingResponse.DECLINED, clock.instant());
        attendees.flush();
        return view(ctx.booking(), m, attendees.findByMeetingId(meetingId), actor);
    }

    // ------------------------------------------------------------------ rappels

    /** Rappelle une fois chaque invité (sauf ceux qui ont refusé) d'un rendez-vous qui commence dans l'heure. */
    @Transactional
    public int sendDueReminders() {
        Instant now = clock.instant();
        int sent = 0;
        for (ProjectMeeting m : meetings.dueForReminder(now, now.plus(REMINDER_LEAD))) {
            for (MeetingAttendee a : attendees.findByMeetingId(m.getId())) {
                if (a.getResponse() != MeetingResponse.DECLINED) {
                    notifications.notify(a.getUserId(), NotificationType.MEETING_REMINDER, m.getTitle(), payload(m.getBookingId(), m.getId()));
                    sent++;
                }
            }
            m.markReminded(now);
        }
        return sent;
    }

    // ------------------------------------------------------------------ utilitaires

    private void checkStart(Instant start) {
        Instant now = clock.instant();
        if (!start.isAfter(now)) {
            throw new BusinessRuleException("MEETING_IN_THE_PAST", "A meeting must start in the future");
        }
        if (start.isAfter(now.plus(MAX_AHEAD))) {
            throw new BusinessRuleException("MEETING_TOO_FAR", "A meeting cannot be planned more than a year ahead");
        }
    }

    /** Utilisateurs invités : la marque (si l'organisateur n'est pas la marque) et les créateurs choisis, tous acceptés. */
    private Set<UUID> guestUsers(Ctx ctx, List<UUID> creatorIds) {
        return guestUsers(ctx, creatorIds, ctx.actor().userId());
    }

    private Set<UUID> guestUsers(Ctx ctx, List<UUID> creatorIds, UUID organizerUserId) {
        Set<UUID> accepted = access.acceptedMembers(ctx.booking().getId()).stream().map(m -> m.getCreatorId()).collect(Collectors.toSet());
        Set<UUID> users = new LinkedHashSet<>();
        for (UUID creatorId : creatorIds == null ? List.<UUID>of() : creatorIds) {
            if (!accepted.contains(creatorId)) {
                throw new BusinessRuleException("ATTENDEE_NOT_IN_TEAM", "Only accepted members of the team can be invited");
            }
            users.add(creatorProfiles.userIdOfCreator(creatorId));
        }
        users.add(brands.userIdOfBrand(ctx.booking().getBrandId()));
        users.remove(organizerUserId);
        if (users.isEmpty()) {
            throw new BusinessRuleException("MEETING_NEEDS_GUESTS", "Invite at least one other participant");
        }
        return users;
    }

    private String urlOf(String requested, String fallback) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        return fallback != null ? fallback : videoBaseUrl + "/yougc-" + UUID.randomUUID();
    }

    private ProjectMeeting meeting(UUID bookingId, UUID meetingId) {
        return meetings.findByIdAndBookingId(meetingId, bookingId).orElseThrow(() -> new ResourceNotFoundException("meeting", meetingId));
    }

    /** Un créateur ne voit que les rendez-vous où il est invité (404 sinon) ; la marque et l'admin voient tout. */
    private ProjectMeeting visible(Actor actor, UUID bookingId, UUID meetingId) {
        ProjectMeeting m = meeting(bookingId, meetingId);
        if (!canSee(actor, attendees.findByMeetingId(meetingId))) {
            throw new ResourceNotFoundException("meeting", meetingId);
        }
        return m;
    }

    private boolean canSee(Actor actor, List<MeetingAttendee> list) {
        return !actor.isCreator() || (list != null && list.stream().anyMatch(a -> a.getUserId().equals(actor.userId())));
    }

    /** L'organisateur ou la marque peuvent modifier ou annuler un rendez-vous encore prévu. */
    private ProjectMeeting manageable(Ctx ctx, UUID bookingId, UUID meetingId) {
        ProjectMeeting m = meeting(bookingId, meetingId);
        if (!ctx.brand() && attendees.findByMeetingIdAndUserId(meetingId, ctx.actor().userId()).isEmpty()) {
            throw new ResourceNotFoundException("meeting", meetingId); // non invité : le rendez-vous n'existe pas pour lui
        }
        if (!ctx.brand() && !m.getOrganizerUserId().equals(ctx.actor().userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the organizer or the brand can change this meeting");
        }
        if (m.getStatus() != MeetingStatus.SCHEDULED) {
            throw new ConflictException("MEETING_CANCELLED", "This meeting is cancelled");
        }
        return m;
    }

    private Map<UUID, List<MeetingAttendee>> attendeesOf(List<ProjectMeeting> list) {
        return list.isEmpty() ? Map.of() : attendees.findByMeetingIdIn(list.stream().map(ProjectMeeting::getId).toList()).stream()
                .collect(Collectors.groupingBy(MeetingAttendee::getMeetingId));
    }

    private MeetingView view(Booking booking, ProjectMeeting m, List<MeetingAttendee> list, Actor actor) {
        List<MeetingAttendee> guests = list == null ? List.of() : list;
        Map<UUID, String> names = access.authorNames(booking, guests.stream().map(MeetingAttendee::getUserId).collect(Collectors.toSet()));
        List<MeetingAttendeeView> views = guests.stream().map(a -> new MeetingAttendeeView(names.getOrDefault(a.getUserId(), ""),
                access.roleOf(booking, a.getUserId()), a.getResponse(), a.getUserId().equals(actor.userId()))).toList();
        MeetingResponse mine = guests.stream().filter(a -> a.getUserId().equals(actor.userId())).map(MeetingAttendee::getResponse)
                .findFirst().orElse(null);
        boolean canManage = !actor.isAdmin() && ProjectAccess.isOpen(booking) && m.getStatus() == MeetingStatus.SCHEDULED
                && (actor.isBrand() || m.getOrganizerUserId().equals(actor.userId()));
        return new MeetingView(m.getId(), m.getBookingId(), m.getTitle(), m.getDescription(), m.getStartsAt(), m.endsAt(),
                m.getDurationMinutes(), m.getMeetingUrl(), m.getStatus(), names.getOrDefault(m.getOrganizerUserId(), ""),
                access.roleOf(booking, m.getOrganizerUserId()), views, mine, canManage, conflicts(m, guests, names),
                m.getCreatedAt());
    }

    /** Invités déjà pris par un autre rendez-vous au même moment : un avertissement, jamais un blocage. */
    private List<String> conflicts(ProjectMeeting m, List<MeetingAttendee> guests, Map<UUID, String> names) {
        if (m.getStatus() != MeetingStatus.SCHEDULED || guests.isEmpty() || !m.endsAt().isAfter(clock.instant())) {
            return List.of();
        }
        return attendees.busyUsers(guests.stream().map(MeetingAttendee::getUserId).toList(), m.getId(), m.getStartsAt(), m.endsAt())
                .stream().map(u -> names.getOrDefault(u, "")).filter(n -> !n.isBlank()).distinct().sorted().toList();
    }

    private static Map<String, Object> payload(UUID bookingId, UUID meetingId) {
        return Map.of("bookingId", bookingId.toString(), "meetingId", meetingId.toString());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
