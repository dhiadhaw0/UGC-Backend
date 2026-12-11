package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rendez-vous d'un projet (invités, réponses, rappels, .ics) et calendrier partagé. */
class MeetingIT extends AbstractPaymentTest {

    @org.springframework.beans.factory.annotation.Autowired
    private MeetingService meetingService;

    private Scenario team() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        return s;
    }

    private String base(Scenario s) {
        return "/api/v1/bookings/" + s.bookingId + "/project/meetings";
    }

    private Map<String, Object> request(String title, Instant at, UUID... creators) {
        return Map.of("title", title, "startsAt", at.toString(), "durationMinutes", 45,
                "creatorIds", java.util.Arrays.stream(creators).map(UUID::toString).toList());
    }

    private Instant in(Duration d) {
        return clock.instant().plus(d);
    }

    private JsonNode create(Scenario s, Account who, String title, Instant at, UUID... creators) throws Exception {
        return body(postJson(base(s), who.accessToken(), request(title, at, creators)).andExpect(status().isCreated()));
    }

    private long notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Long.class, userId, type);
    }

    private String responseOf(JsonNode meeting, boolean brand) {
        for (JsonNode a : meeting.get("attendees")) {
            if (a.get("role").asText().equals(brand ? "BRAND" : "CREATOR")) {
                return a.get("response").asText();
            }
        }
        throw new IllegalStateException("no such attendee");
    }

    // ------------------------------------------------------------------ création et visibilité

    @Test
    void theBrandPlansAMeetingWithAGeneratedVideoRoomAndOnlyInviteesSeeIt() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);

        assertThat(m.get("meetingUrl").asText()).startsWith("https://meet.jit.si/yougc-");
        assertThat(m.get("status").asText()).isEqualTo("SCHEDULED");
        assertThat(m.get("organizerRole").asText()).isEqualTo("BRAND");
        assertThat(m.get("canManage").asBoolean()).isTrue();
        assertThat(m.get("attendees")).hasSize(2);
        assertThat(responseOf(m, true)).isEqualTo("ACCEPTED");
        assertThat(responseOf(m, false)).isEqualTo("INVITED");
        assertThat(notifications(s.videographer.userId(), "MEETING_INVITED")).isEqualTo(1);
        assertThat(notifications(s.brand.userId(), "MEETING_INVITED")).isZero();
        // deux salles différentes ne partagent jamais le même nom
        assertThat(create(s, s.brand, "Autre", in(Duration.ofHours(6)), s.videographerId).get("meetingUrl").asText())
                .isNotEqualTo(m.get("meetingUrl").asText());

        assertThat(body(getJson(base(s), s.videographer.accessToken()))).hasSize(2);
        assertThat(body(getJson(base(s), s.audio.accessToken()))).as("l'ingénieur son n'est pas invité").isEmpty();
        assertThat(body(getJson(base(s), s.brand.accessToken()))).hasSize(2);
        assertThat(body(getJson(base(s), adminAccount().accessToken()))).hasSize(2);
        getJson(base(s), registerCreator("Intruse", "PHOTOGRAPHER").accessToken()).andExpect(status().isNotFound());
        getJson(base(s) + "/" + m.get("id").asText() + "/ics", s.audio.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void aCreatorCanOrganizeAndTheBrandIsAlwaysInvited() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.videographer, "Repérage", in(Duration.ofHours(30)), s.audioId);

        assertThat(m.get("organizerRole").asText()).isEqualTo("CREATOR");
        assertThat(m.get("attendees")).hasSize(3);
        assertThat(notifications(s.brand.userId(), "MEETING_INVITED")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "MEETING_INVITED")).isEqualTo(1);
        assertThat(notifications(s.videographer.userId(), "MEETING_INVITED")).isZero();
        // un lien de visio fourni est gardé tel quel
        postJson(base(s), s.videographer.accessToken(), Map.of("title", "Avec mon lien", "startsAt", in(Duration.ofHours(48)).toString(),
                "durationMinutes", 30, "meetingUrl", "https://visio.exemple.tn/salle-42")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.meetingUrl").value("https://visio.exemple.tn/salle-42"));
    }

    @Test
    void timesDurationsGuestsAndLinksAreValidated() throws Exception {
        Scenario s = team();
        UUID outsider = creatorIdOf(registerCreator("Intruse", "PHOTOGRAPHER"));
        Instant ok = in(Duration.ofHours(5));

        postJson(base(s), s.brand.accessToken(), request("Passé", in(Duration.ofMinutes(-5)), s.videographerId))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MEETING_IN_THE_PAST"));
        postJson(base(s), s.brand.accessToken(), request("Trop loin", in(Duration.ofDays(400)), s.videographerId))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MEETING_TOO_FAR"));
        postJson(base(s), s.brand.accessToken(), request("Inconnue", ok, outsider))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ATTENDEE_NOT_IN_TEAM"));
        postJson(base(s), s.brand.accessToken(), request("Seule", ok))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MEETING_NEEDS_GUESTS"));
        postJson(base(s), s.brand.accessToken(), Map.of("title", "Court", "startsAt", ok.toString(), "durationMinutes", 10,
                "creatorIds", List.of(s.videographerId.toString()))).andExpect(status().isBadRequest());
        postJson(base(s), s.brand.accessToken(), Map.of("title", "Lien", "startsAt", ok.toString(), "durationMinutes", 30,
                "creatorIds", List.of(s.videographerId.toString()), "meetingUrl", "http://pas-securise.test/x")).andExpect(status().isBadRequest());
        postJson(base(s), s.brand.accessToken(), Map.of("title", " ", "startsAt", ok.toString(), "durationMinutes", 30,
                "creatorIds", List.of(s.videographerId.toString()))).andExpect(status().isBadRequest());
        postJson(base(s), adminAccount().accessToken(), request("Admin", ok, s.videographerId)).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ réponses, modification, annulation

    @Test
    void inviteesRespondAndAChangedTimeAsksEveryoneAgain() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId, s.audioId);
        String url = base(s) + "/" + m.get("id").asText();

        postJson(url + "/respond", s.videographer.accessToken(), Map.of("accept", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.myResponse").value("ACCEPTED"));
        postJson(url + "/respond", s.audio.accessToken(), Map.of("accept", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.myResponse").value("DECLINED"));
        postJson(url + "/respond", registerCreator("Intruse", "PHOTOGRAPHER").accessToken(), Map.of("accept", true)).andExpect(status().isNotFound());

        // seuls l'organisateur et la marque modifient ; un invité ne peut pas
        Map<String, Object> moved = request("Point d'étape", in(Duration.ofHours(8)), s.videographerId, s.audioId);
        putJson(url, s.videographer.accessToken(), moved).andExpect(status().isForbidden());
        JsonNode updated = body(putJson(url, s.brand.accessToken(), moved).andExpect(status().isOk()));
        assertThat(updated.get("attendees")).allSatisfy(a -> {
            if (a.get("role").asText().equals("CREATOR")) {
                assertThat(a.get("response").asText()).isEqualTo("INVITED");
            }
        });
        assertThat(notifications(s.videographer.userId(), "MEETING_UPDATED")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "MEETING_UPDATED")).isEqualTo(1);
        assertThat(notifications(s.brand.userId(), "MEETING_UPDATED")).as("pas de notification à celui qui modifie").isZero();
    }

    @Test
    void guestsCanBeAddedAndRemovedWhenAMeetingIsEdited() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);
        String url = base(s) + "/" + m.get("id").asText();
        assertThat(body(getJson(base(s), s.audio.accessToken()))).isEmpty();

        // l'ingénieur son est ajouté, le vidéaste retiré : la marque garde la même heure
        JsonNode updated = body(putJson(url, s.brand.accessToken(), request("Point d'étape", java.time.Instant.parse(m.get("startsAt").asText()), s.audioId))
                .andExpect(status().isOk()));
        assertThat(updated.get("attendees")).hasSize(2);
        assertThat(notifications(s.audio.userId(), "MEETING_INVITED")).isEqualTo(1);
        assertThat(body(getJson(base(s), s.audio.accessToken()))).hasSize(1);
        assertThat(body(getJson(base(s), s.videographer.accessToken()))).isEmpty();
    }

    @Test
    void cancellingWarnsTheGuestsAndFreezesTheMeeting() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);
        String url = base(s) + "/" + m.get("id").asText();

        postJson(url + "/cancel", s.audio.accessToken(), null).andExpect(status().isNotFound());
        postJson(url + "/cancel", s.videographer.accessToken(), null).andExpect(status().isForbidden());
        postJson(url + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(notifications(s.videographer.userId(), "MEETING_CANCELLED")).isEqualTo(1);
        postJson(url + "/cancel", s.brand.accessToken(), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEETING_CANCELLED"));
        postJson(url + "/respond", s.videographer.accessToken(), Map.of("accept", true)).andExpect(status().isConflict());
        putJson(url, s.brand.accessToken(), request("x", in(Duration.ofHours(9)), s.videographerId)).andExpect(status().isConflict());
        // un rendez-vous annulé sort du calendrier
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(body(getJson("/api/v1/bookings/" + s.bookingId + "/project/calendar?from=" + today + "&to=" + today.plusDays(7),
                s.brand.accessToken()))).isEmpty();
    }

    @Test
    void aClosedBookingNoLongerAcceptsMeetingChanges() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));

        postJson(base(s), s.brand.accessToken(), request("Tard", in(Duration.ofHours(9)), s.videographerId))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        postJson(base(s) + "/" + m.get("id").asText() + "/respond", s.videographer.accessToken(), Map.of("accept", true)).andExpect(status().isConflict());
        getJson(base(s), s.videographer.accessToken()).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ rappels et .ics

    @Test
    void remindersGoOnceToEveryInviteeWhoDidNotDeclineAndAreRearmedByANewTime() throws Exception {
        Scenario s = team();
        JsonNode soon = create(s, s.brand, "Dans une demi-heure", in(Duration.ofMinutes(30)), s.videographerId, s.audioId);
        create(s, s.brand, "Demain", in(Duration.ofHours(26)), s.videographerId);
        postJson(base(s) + "/" + soon.get("id").asText() + "/respond", s.audio.accessToken(), Map.of("accept", false)).andExpect(status().isOk());

        meetingService.sendDueReminders();

        assertThat(notifications(s.brand.userId(), "MEETING_REMINDER")).isEqualTo(1);
        assertThat(notifications(s.videographer.userId(), "MEETING_REMINDER")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "MEETING_REMINDER")).as("a refusé").isZero();

        meetingService.sendDueReminders();
        assertThat(notifications(s.videographer.userId(), "MEETING_REMINDER")).as("pas de doublon").isEqualTo(1);

        putJson(base(s) + "/" + soon.get("id").asText(), s.brand.accessToken(), request("Dans une demi-heure", in(Duration.ofMinutes(40)), s.videographerId, s.audioId))
                .andExpect(status().isOk());
        meetingService.sendDueReminders();
        assertThat(notifications(s.videographer.userId(), "MEETING_REMINDER")).isEqualTo(2);
    }

    @Test
    void theMeetingCanBeExportedAsAnIcsFile() throws Exception {
        Scenario s = team();
        JsonNode m = create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);

        var result = getJson(base(s) + "/" + m.get("id").asText() + "/ics", s.videographer.accessToken()).andExpect(status().isOk()).andReturn();
        String ics = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(result.getResponse().getContentType()).startsWith("text/calendar");
        assertThat(ics).startsWith("BEGIN:VCALENDAR").contains("SUMMARY:Point d'étape").contains(m.get("meetingUrl").asText())
                .contains("UID:" + m.get("id").asText() + "@yougc");
    }

    // ------------------------------------------------------------------ calendrier

    @Test
    void theCalendarMergesMeetingsMilestonesAndTasksAndRespectsWhatEachOneMaySee() throws Exception {
        Scenario s = team();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String project = "/api/v1/bookings/" + s.bookingId + "/project";
        create(s, s.brand, "Point d'étape", in(Duration.ofHours(5)), s.videographerId);
        create(s, s.brand, "Réunion privée", in(Duration.ofHours(30)), s.audioId);
        postJson(project + "/milestones", s.brand.accessToken(), Map.of("title", "Premier jet", "dueDate", today.plusDays(2).toString()))
                .andExpect(status().isCreated());
        postJson(project + "/tasks", s.brand.accessToken(), Map.of("title", "Montage", "dueDate", today.plusDays(3).toString(),
                "assigneeCreatorId", s.videographerId.toString())).andExpect(status().isCreated());
        postJson(project + "/tasks", s.brand.accessToken(), Map.of("title", "Mixage", "dueDate", today.plusDays(3).toString(),
                "assigneeCreatorId", s.audioId.toString())).andExpect(status().isCreated());
        postJson(project + "/milestones", s.brand.accessToken(), Map.of("title", "Hors fenêtre", "dueDate", today.plusDays(40).toString()))
                .andExpect(status().isCreated());
        String window = "?from=" + today + "&to=" + today.plusDays(10);

        JsonNode brand = body(getJson(project + "/calendar" + window, s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(titles(brand)).containsExactlyInAnyOrder("Point d'étape", "Réunion privée", "Premier jet", "Montage", "Mixage");
        assertThat(kinds(brand)).contains("MEETING", "MILESTONE", "TASK");
        // triée par jour : les rendez-vous du jour avant les échéances des jours suivants
        assertThat(brand.get(brand.size() - 1).get("date").asText()).isEqualTo(today.plusDays(3).toString());

        // le vidéaste ne voit que son rendez-vous, le jalon (commun) et sa propre tâche
        JsonNode videographer = body(getJson(project + "/calendar" + window, s.videographer.accessToken()).andExpect(status().isOk()));
        assertThat(titles(videographer)).containsExactlyInAnyOrder("Point d'étape", "Premier jet", "Montage");

        // mon agenda : même chose, tous projets confondus
        assertThat(titles(body(getJson("/api/v1/calendar" + window, s.videographer.accessToken()).andExpect(status().isOk()))))
                .containsExactlyInAnyOrder("Point d'étape", "Premier jet", "Montage");
        assertThat(titles(body(getJson("/api/v1/calendar" + window, s.brand.accessToken()).andExpect(status().isOk()))))
                .contains("Point d'étape", "Premier jet", "Montage", "Mixage");
        assertThat(body(getJson("/api/v1/calendar" + window, registerBrand("Autre").accessToken()))).isEmpty();
    }

    @Test
    void theCalendarWindowIsChecked() throws Exception {
        Scenario s = team();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String project = "/api/v1/bookings/" + s.bookingId + "/project/calendar";

        getJson(project + "?from=" + today + "&to=" + today, s.brand.accessToken()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        getJson(project + "?from=" + today + "&to=" + today.plusDays(63), s.brand.accessToken()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("RANGE_TOO_LARGE"));
        getJson(project + "?from=" + today + "&to=" + today.plusDays(62), s.brand.accessToken()).andExpect(status().isOk());
        getJson(project + "?from=pas-une-date&to=" + today, s.brand.accessToken()).andExpect(status().isBadRequest());
        getJson(project + "?from=" + today + "&to=" + today.plusDays(5), registerCreator("Intruse", "PHOTOGRAPHER").accessToken())
                .andExpect(status().isNotFound());
        getJson("/api/v1/calendar?from=" + today + "&to=" + today.plusDays(5), adminAccount().accessToken()).andExpect(status().isForbidden());
    }

    private static List<String> titles(JsonNode items) {
        return StreamSupport.stream(items.spliterator(), false).map(i -> i.get("title").asText()).toList();
    }

    private static List<String> kinds(JsonNode items) {
        return StreamSupport.stream(items.spliterator(), false).map(i -> i.get("kind").asText()).toList();
    }

    // ------------------------------------------------------------------ fuseau horaire et conflits d'agenda

    @Test
    void calendarDaysFollowTheUsersTimeZone() throws Exception {
        Scenario s = team();
        // un rendez-vous à 23 h 30 UTC : le jour suivant à Tunis (UTC+1), le même jour à Londres (UTC)
        Instant lateEvening = clock.instant().plus(Duration.ofDays(3)).atZone(ZoneOffset.UTC).toLocalDate().atTime(23, 30)
                .toInstant(ZoneOffset.UTC);
        create(s, s.brand, "Tard le soir", lateEvening, s.videographerId);
        LocalDate utcDay = lateEvening.atZone(ZoneOffset.UTC).toLocalDate();
        String project = "/api/v1/bookings/" + s.bookingId + "/project/calendar";

        JsonNode utc = body(getJson(project + "?from=" + utcDay + "&to=" + utcDay.plusDays(1), s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(utc).hasSize(1);
        assertThat(utc.get(0).get("date").asText()).isEqualTo(utcDay.toString());

        // à UTC+1 : ce rendez-vous est le lendemain, absent de la fenêtre du jour UTC, présent dans celle du lendemain
        assertThat(body(getJson(project + "?from=" + utcDay + "&to=" + utcDay.plusDays(1) + "&tzOffsetMinutes=60", s.brand.accessToken()))).isEmpty();
        JsonNode tunis = body(getJson(project + "?from=" + utcDay.plusDays(1) + "&to=" + utcDay.plusDays(2) + "&tzOffsetMinutes=60",
                s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(tunis).hasSize(1);
        assertThat(tunis.get(0).get("date").asText()).isEqualTo(utcDay.plusDays(1).toString());
        // à UTC-5 : encore le même jour, 18 h 30
        assertThat(body(getJson(project + "?from=" + utcDay + "&to=" + utcDay.plusDays(1) + "&tzOffsetMinutes=-300", s.brand.accessToken()))).hasSize(1);

        getJson(project + "?from=" + utcDay + "&to=" + utcDay.plusDays(1) + "&tzOffsetMinutes=900", s.brand.accessToken()).andExpect(status().isBadRequest());
        getJson("/api/v1/calendar?from=" + utcDay.plusDays(1) + "&to=" + utcDay.plusDays(2) + "&tzOffsetMinutes=60", s.videographer.accessToken())
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void aMeetingWarnsWhenAnInviteeIsAlreadyBusyAtTheSameTime() throws Exception {
        Scenario s = team();
        Instant at = in(Duration.ofHours(6));
        JsonNode first = create(s, s.brand, "Premier", at, s.videographerId);
        assertThat(first.get("conflicts")).isEmpty();

        // même créneau (chevauchement) avec le même invité : avertissement nominatif, jamais un blocage
        JsonNode second = create(s, s.brand, "Second", at.plus(Duration.ofMinutes(20)), s.videographerId, s.audioId);
        assertThat(StreamSupport.stream(second.get("conflicts").spliterator(), false).map(JsonNode::asText).toList()).hasSize(2);
        // à la suite (pas de chevauchement) : aucun conflit
        assertThat(create(s, s.brand, "Après", at.plus(Duration.ofHours(2)), s.videographerId).get("conflicts")).isEmpty();

        // un invité qui a refusé le premier n'est plus en conflit
        postJson(base(s) + "/" + first.get("id").asText() + "/respond", s.videographer.accessToken(), Map.of("accept", false)).andExpect(status().isOk());
        JsonNode reread = StreamSupport.stream(body(getJson(base(s), s.brand.accessToken())).spliterator(), false)
                .filter(m -> m.get("title").asText().equals("Second")).findFirst().orElseThrow();
        assertThat(StreamSupport.stream(reread.get("conflicts").spliterator(), false).map(JsonNode::asText).toList()).hasSize(1);
        // un rendez-vous annulé ne gêne personne
        postJson(base(s) + "/" + second.get("id").asText() + "/cancel", s.brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.conflicts.length()").value(0));
    }
}
