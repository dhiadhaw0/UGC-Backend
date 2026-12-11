package com.yougc.controller;

import com.yougc.dto.MeetingDtos.CalendarItemView;
import com.yougc.dto.MeetingDtos.MeetingRequest;
import com.yougc.dto.MeetingDtos.MeetingResponseRequest;
import com.yougc.dto.MeetingDtos.MeetingView;
import com.yougc.security.CurrentUser;
import com.yougc.service.CalendarService;
import com.yougc.service.MeetingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Rendez-vous d'un projet et calendrier partagé. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "project meetings")
public class MeetingController {

    private final MeetingService meetings;
    private final CalendarService calendar;

    public MeetingController(MeetingService meetings, CalendarService calendar) {
        this.meetings = meetings;
        this.calendar = calendar;
    }

    @GetMapping("/bookings/{bookingId}/project/meetings")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Rendez-vous du projet, par date (un créateur ne voit que ceux où il est invité)")
    public List<MeetingView> projectMeetings(@PathVariable UUID bookingId) {
        return meetings.list(CurrentUser.actor(), bookingId);
    }

    @PostMapping("/bookings/{bookingId}/project/meetings")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Planifie un rendez-vous (la marque est toujours invitée) ; sans lien fourni, une salle de visio est générée")
    public MeetingView createProjectMeeting(@PathVariable UUID bookingId, @Valid @RequestBody MeetingRequest request) {
        return meetings.create(CurrentUser.actor(), bookingId, request);
    }

    @PutMapping("/bookings/{bookingId}/project/meetings/{meetingId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Modifie un rendez-vous (organisateur ou marque) ; un nouvel horaire redemande la réponse de chacun")
    public MeetingView updateProjectMeeting(@PathVariable UUID bookingId, @PathVariable UUID meetingId,
                                            @Valid @RequestBody MeetingRequest request) {
        return meetings.update(CurrentUser.actor(), bookingId, meetingId, request);
    }

    @PostMapping("/bookings/{bookingId}/project/meetings/{meetingId}/cancel")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Annule un rendez-vous (organisateur ou marque) ; les invités sont prévenus")
    public MeetingView cancelProjectMeeting(@PathVariable UUID bookingId, @PathVariable UUID meetingId) {
        return meetings.cancel(CurrentUser.actor(), bookingId, meetingId);
    }

    @PostMapping("/bookings/{bookingId}/project/meetings/{meetingId}/respond")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Accepte ou refuse un rendez-vous auquel on est invité")
    public MeetingView respondToProjectMeeting(@PathVariable UUID bookingId, @PathVariable UUID meetingId,
                                               @Valid @RequestBody MeetingResponseRequest request) {
        return meetings.respond(CurrentUser.actor(), bookingId, meetingId, request.accept());
    }

    @GetMapping("/bookings/{bookingId}/project/meetings/{meetingId}/ics")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Le rendez-vous au format iCalendar (.ics), à ajouter à l'agenda du téléphone")
    public ResponseEntity<byte[]> projectMeetingIcs(@PathVariable UUID bookingId, @PathVariable UUID meetingId) {
        String ics = meetings.ics(CurrentUser.actor(), bookingId, meetingId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/calendar;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("rendez-vous.ics").build().toString())
                .body(ics.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/bookings/{bookingId}/project/calendar")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Calendrier du projet sur [from, to[ (62 jours au plus) : rendez-vous, échéances de jalons et de tâches, tournage ; tzOffsetMinutes = décalage du fuseau de l'utilisateur par rapport à UTC")
    public List<CalendarItemView> projectCalendar(@PathVariable UUID bookingId,
                                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                  @RequestParam(defaultValue = "0") int tzOffsetMinutes) {
        return calendar.ofBooking(CurrentUser.actor(), bookingId, from, to, tzOffsetMinutes);
    }

    @GetMapping("/calendar")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Mon agenda sur [from, to[ (62 jours au plus), tous projets confondus")
    public List<CalendarItemView> myCalendar(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(defaultValue = "0") int tzOffsetMinutes) {
        return calendar.ofUser(CurrentUser.actor(), from, to, tzOffsetMinutes);
    }
}
