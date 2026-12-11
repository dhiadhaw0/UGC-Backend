package com.yougc.dto;

import com.yougc.enums.CalendarItemKind;
import com.yougc.enums.MeetingResponse;
import com.yougc.enums.MeetingStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Rendez-vous d'un projet et calendrier partagé. */
public final class MeetingDtos {

    private MeetingDtos() {
    }

    /** {@code role} : BRAND ou CREATOR. */
    public record MeetingAttendeeView(String name, String role, MeetingResponse response, boolean you) {
    }

    /**
     * {@code myResponse} : null pour un lecteur qui n'est pas invité (admin). {@code conflicts} : noms des invités déjà pris
     * par un autre rendez-vous au même moment (avertissement, jamais un blocage).
     */
    public record MeetingView(UUID id, UUID bookingId, String title, String description, Instant startsAt, Instant endsAt,
                              int durationMinutes, String meetingUrl, MeetingStatus status, String organizerName,
                              String organizerRole, List<MeetingAttendeeView> attendees, MeetingResponse myResponse,
                              boolean canManage, List<String> conflicts, Instant createdAt) {
    }

    /**
     * POST / PUT : la marque est toujours invitée ; {@code creatorIds} = les créateurs acceptés à inviter en plus.
     * Sans {@code meetingUrl}, le serveur génère une salle de visio à nom aléatoire.
     */
    public record MeetingRequest(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 1000) String description,
            @NotNull Instant startsAt,
            @NotNull @Min(15) @Max(480) Integer durationMinutes,
            @Size(max = 10) List<UUID> creatorIds,
            @Size(max = 500) @Pattern(regexp = "^(https://\\S+)?$", message = "must be an https URL") String meetingUrl) {
    }

    public record MeetingResponseRequest(@NotNull Boolean accept) {
    }

    /**
     * Une ligne du calendrier. {@code date} : jour UTC ; {@code startsAt} et {@code durationMinutes} seulement pour un
     * rendez-vous ; {@code status} : état du jalon, de la tâche ou du rendez-vous.
     */
    public record CalendarItemView(CalendarItemKind kind, UUID id, UUID bookingId, String bookingTitle, String title,
                                   LocalDate date, Instant startsAt, Integer durationMinutes, boolean allDay, String status) {
    }
}
