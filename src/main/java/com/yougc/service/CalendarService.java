package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.MeetingDtos.CalendarItemView;
import com.yougc.entity.Booking;
import com.yougc.entity.MeetingAttendee;
import com.yougc.entity.ProjectMeeting;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.CalendarItemKind;
import com.yougc.exception.BusinessRuleException;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.BookingRepository;
import com.yougc.repository.MeetingAttendeeRepository;
import com.yougc.repository.ProjectMeetingRepository;
import com.yougc.repository.ProjectMilestoneRepository;
import com.yougc.repository.ProjectTaskRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Calendrier partagé : rendez-vous, échéances de jalons et de tâches, tournage. Par projet (tous les participants) ou
 * pour l'utilisateur connecté, tous projets confondus. Les jours sont des jours de l'utilisateur (décalage {@code tzOffsetMinutes}, UTC par défaut) ; la fenêtre est
 * {@code [from, to)}, de 62 jours au plus.
 */
@Service
public class CalendarService {

    static final int MAX_DAYS = 62;
    static final int MAX_BOOKINGS = 200;
    /** Plus grand décalage de fuseau horaire par rapport à UTC, en minutes (UTC+14). */
    static final int MAX_OFFSET = 840;

    private final ProjectAccess access;
    private final BookingRepository bookings;
    private final BookingMemberRepository members;
    private final ProjectMeetingRepository meetings;
    private final MeetingAttendeeRepository attendees;
    private final ProjectMilestoneRepository milestones;
    private final ProjectTaskRepository tasks;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;

    public CalendarService(ProjectAccess access, BookingRepository bookings, BookingMemberRepository members,
                           ProjectMeetingRepository meetings, MeetingAttendeeRepository attendees,
                           ProjectMilestoneRepository milestones, ProjectTaskRepository tasks, BrandProfileService brands,
                           CreatorProfileService creatorProfiles) {
        this.access = access;
        this.bookings = bookings;
        this.members = members;
        this.meetings = meetings;
        this.attendees = attendees;
        this.milestones = milestones;
        this.tasks = tasks;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
    }

    @Transactional(readOnly = true)
    public List<CalendarItemView> ofBooking(Actor actor, UUID bookingId, LocalDate from, LocalDate to, int offsetMinutes) {
        checkWindow(from, to, offsetMinutes);
        Booking booking = access.reader(actor, bookingId);
        return items(actor, List.of(booking), from, to, offsetMinutes);
    }

    @Transactional(readOnly = true)
    public List<CalendarItemView> ofUser(Actor actor, LocalDate from, LocalDate to, int offsetMinutes) {
        checkWindow(from, to, offsetMinutes);
        List<Booking> mine;
        if (actor.isBrand()) {
            mine = bookings.findByBrandId(brands.brandIdOf(actor.userId()), PageRequest.of(0, MAX_BOOKINGS)).getContent();
        } else {
            List<UUID> ids = members.acceptedBookingIds(creatorProfiles.creatorIdOf(actor.userId()));
            mine = bookings.findAllById(ids.stream().limit(MAX_BOOKINGS).toList());
        }
        return items(actor, mine.stream().filter(b -> b.getStatus() != BookingStatus.CANCELLED).toList(), from, to, offsetMinutes);
    }

    private static void checkWindow(LocalDate from, LocalDate to, int offsetMinutes) {
        if (offsetMinutes < -MAX_OFFSET || offsetMinutes > MAX_OFFSET) {
            throw new com.yougc.exception.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "tzOffsetMinutes must be between -840 and 840");
        }
        if (!to.isAfter(from)) {
            throw new BusinessRuleException("INVALID_RANGE", "'to' must be after 'from'");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) {
            throw new BusinessRuleException("RANGE_TOO_LARGE", "Ask for at most " + MAX_DAYS + " days at a time");
        }
    }

    /**
     * Les jours de la fenêtre sont les jours de l'utilisateur : {@code offsetMinutes} est le décalage de son fuseau par
     * rapport à UTC (Tunis : 60). Les échéances (dates sans heure) ne bougent pas.
     */
    private List<CalendarItemView> items(Actor actor, List<Booking> list, LocalDate from, LocalDate to, int offsetMinutes) {
        if (list.isEmpty()) {
            return List.of();
        }
        Set<UUID> ids = list.stream().map(Booking::getId).collect(Collectors.toSet());
        Map<UUID, String> titles = new java.util.HashMap<>();
        list.forEach(b -> titles.put(b.getId(), b.getTitle()));
        List<CalendarItemView> out = new ArrayList<>();

        List<ProjectMeeting> found = meetings.scheduledIn(ids, from.atStartOfDay().toInstant(ZoneOffset.UTC).minusSeconds(offsetMinutes * 60L),
                to.atStartOfDay().toInstant(ZoneOffset.UTC).minusSeconds(offsetMinutes * 60L));
        Map<UUID, List<MeetingAttendee>> byMeeting = found.isEmpty() ? Map.of()
                : attendees.findByMeetingIdIn(found.stream().map(ProjectMeeting::getId).toList()).stream()
                .collect(Collectors.groupingBy(MeetingAttendee::getMeetingId));
        for (ProjectMeeting m : found) {
            if (actor.isCreator() && byMeeting.getOrDefault(m.getId(), List.of()).stream().noneMatch(a -> a.getUserId().equals(actor.userId()))) {
                continue; // un créateur ne voit que ses rendez-vous
            }
            out.add(new CalendarItemView(CalendarItemKind.MEETING, m.getId(), m.getBookingId(), titles.get(m.getBookingId()), m.getTitle(),
                    m.getStartsAt().plusSeconds(offsetMinutes * 60L).atZone(ZoneOffset.UTC).toLocalDate(), m.getStartsAt(), m.getDurationMinutes(), false, m.getStatus().name()));
        }
        milestones.dueBetween(ids, from, to).forEach(m -> out.add(new CalendarItemView(CalendarItemKind.MILESTONE, m.getId(),
                m.getBookingId(), titles.get(m.getBookingId()), m.getTitle(), m.getDueDate(), null, null, true, m.getStatus().name())));
        UUID myCreator = actor.isCreator() ? creatorProfiles.creatorIdOf(actor.userId()) : null;
        tasks.dueBetween(ids, from, to).stream().filter(t -> myCreator == null || myCreator.equals(t.getAssigneeCreatorId()))
                .forEach(t -> out.add(new CalendarItemView(CalendarItemKind.TASK, t.getId(), t.getBookingId(), titles.get(t.getBookingId()),
                        t.getTitle(), t.getDueDate(), null, null, true, t.getStatus().name())));
        for (Booking b : list) {
            LocalDate shoot = b.getShootDate();
            if (shoot != null && !shoot.isBefore(from) && shoot.isBefore(to)) {
                out.add(new CalendarItemView(CalendarItemKind.SHOOT, b.getId(), b.getId(), b.getTitle(),
                        b.getShootLocation() == null ? "" : b.getShootLocation(), shoot, null, null, true, b.getStatus().name()));
            }
        }
        out.sort(Comparator.comparing(CalendarItemView::date)
                .thenComparing(i -> i.startsAt() == null ? java.time.Instant.MIN : i.startsAt())
                .thenComparing(CalendarItemView::title));
        return out;
    }
}
