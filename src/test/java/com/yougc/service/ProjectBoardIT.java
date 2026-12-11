package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tableau de projet : jalons, fil de validation, tâches, droits, réservation close et rappels d'échéance. */
class ProjectBoardIT extends AbstractPaymentTest {

    @org.springframework.beans.factory.annotation.Autowired
    private ProjectService projectService;

    private String url(Scenario s, String suffix) {
        return "/api/v1/bookings/" + s.bookingId + "/project" + suffix;
    }

    private Scenario team() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        return s;
    }

    private String milestone(Scenario s, String title, LocalDate due) throws Exception {
        Map<String, Object> body = due == null ? Map.of("title", title) : Map.of("title", title, "dueDate", due.toString());
        return body(postJson(url(s, "/milestones"), s.brand.accessToken(), body).andExpect(status().isCreated())).get("id").asText();
    }

    private long notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Long.class, userId, type);
    }

    private JsonNode board(Scenario s, String token) throws Exception {
        return body(getJson(url(s, ""), token).andExpect(status().isOk()));
    }

    // ------------------------------------------------------------------ droits

    @Test
    void theTeamReadsTheBoardOutsidersGetA404AndAdminsCannotWrite() throws Exception {
        Scenario s = team();
        milestone(s, "Premier jet", null);

        assertThat(board(s, s.brand.accessToken()).get("milestones")).hasSize(1);
        assertThat(board(s, s.videographer.accessToken()).get("milestones")).hasSize(1);
        assertThat(board(s, s.audio.accessToken()).get("open").asBoolean()).isTrue();

        String outsider = registerCreator("Intruse", "PHOTOGRAPHER").accessToken();
        getJson(url(s, ""), outsider).andExpect(status().isNotFound());
        getJson(url(s, ""), registerBrand("Autre").accessToken()).andExpect(status().isNotFound());
        postJson(url(s, "/milestones"), registerBrand("Autre").accessToken(), Map.of("title", "x")).andExpect(status().isNotFound());

        String admin = adminAccount().accessToken();
        getJson(url(s, ""), admin).andExpect(status().isOk());
        postJson(url(s, "/milestones"), admin, Map.of("title", "x")).andExpect(status().isForbidden());
    }

    @Test
    void onlyTheBrandManagesMilestones() throws Exception {
        Scenario s = team();
        postJson(url(s, "/milestones"), s.videographer.accessToken(), Map.of("title", "Idée")).andExpect(status().isForbidden());
        postJson(url(s, "/milestones"), s.brand.accessToken(), Map.of("title", " ")).andExpect(status().isBadRequest());
        String id = milestone(s, "Premier jet", null);

        putJson(url(s, "/milestones/" + id), s.videographer.accessToken(), Map.of("title", "Piraté")).andExpect(status().isForbidden());
        putJson(url(s, "/milestones/" + id), s.brand.accessToken(), Map.of("title", "Premier jet v2", "description", "Avec musique"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Premier jet v2"));
        deleteJson(url(s, "/milestones/" + id), s.videographer.accessToken()).andExpect(status().isForbidden());
        deleteJson(url(s, "/milestones/" + id), s.brand.accessToken()).andExpect(status().isNoContent());
        assertThat(board(s, s.brand.accessToken()).get("milestones")).isEmpty();
    }

    // ------------------------------------------------------------------ validation d'un jalon

    @Test
    void theCreatorSubmitsTheBrandApprovesAndTheMilestoneIsLocked() throws Exception {
        Scenario s = team();
        String id = milestone(s, "Premier jet", null);
        String base = url(s, "/milestones/" + id);

        // la marque ne soumet pas ; un jalon prévu ne s'approuve pas
        postJson(base + "/submit", s.brand.accessToken(), null).andExpect(status().isForbidden());
        postJson(base + "/approve", s.brand.accessToken(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_MILESTONE_STATE"));

        postJson(base + "/start", s.videographer.accessToken(), null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        postJson(base + "/start", s.videographer.accessToken(), null).andExpect(status().isConflict());
        postJson(base + "/submit", s.videographer.accessToken(), Map.of("message", "Voici le premier jet"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"));
        assertThat(notifications(s.brand.userId(), "MILESTONE_SUBMITTED")).isEqualTo(1);

        // un créateur n'approuve pas ; la marque doit motiver une demande de changements
        postJson(base + "/approve", s.videographer.accessToken(), null).andExpect(status().isForbidden());
        postJson(base + "/request-changes", s.brand.accessToken(), Map.of("message", " ")).andExpect(status().isBadRequest());
        postJson(base + "/request-changes", s.brand.accessToken(), Map.of("message", "Plus de rythme au début"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CHANGES_REQUESTED"));
        assertThat(notifications(s.videographer.userId(), "MILESTONE_CHANGES_REQUESTED")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "MILESTONE_CHANGES_REQUESTED")).isEqualTo(1);

        postJson(base + "/submit", s.audio.accessToken(), Map.of("message", "Corrigé")).andExpect(status().isOk());
        postJson(base + "/approve", s.brand.accessToken(), Map.of("message", "Parfait")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(notifications(s.videographer.userId(), "MILESTONE_APPROVED")).isEqualTo(1);

        // verrouillé : plus de modification, de suppression, de décision ; les commentaires restent permis
        putJson(base, s.brand.accessToken(), Map.of("title", "Trop tard")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MILESTONE_LOCKED"));
        deleteJson(base, s.brand.accessToken()).andExpect(status().isConflict());
        postJson(base + "/request-changes", s.brand.accessToken(), Map.of("message", "Finalement")).andExpect(status().isConflict());
        postJson(base + "/comments", s.videographer.accessToken(), Map.of("message", "Merci !")).andExpect(status().isCreated());

        JsonNode thread = body(getJson(base + "/events", s.brand.accessToken()).andExpect(status().isOk()));
        var kinds = StreamSupport.stream(thread.spliterator(), false).map(e -> e.get("kind").asText()).toList();
        assertThat(kinds).containsExactly("SUBMITTED", "CHANGES_REQUESTED", "SUBMITTED", "APPROVED", "COMMENT");
        assertThat(thread.get(0).get("authorRole").asText()).isEqualTo("CREATOR");
        assertThat(thread.get(1).get("authorRole").asText()).isEqualTo("BRAND");
        assertThat(thread.get(1).get("message").asText()).isEqualTo("Plus de rythme au début");
        assertThat(thread.get(1).get("authorName").asText()).isNotBlank();
        assertThat(board(s, s.brand.accessToken()).get("milestones").get(0).get("eventCount").asInt()).isEqualTo(5);
    }

    // ------------------------------------------------------------------ tâches

    @Test
    void tasksAreAssignedToTeamMembersAndTheirStateIsChangedByTheAssignee() throws Exception {
        Scenario s = team();
        String ms = milestone(s, "Premier jet", null);
        UUID outsider = creatorIdOf(registerCreator("Intruse", "PHOTOGRAPHER"));

        postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Montage", "assigneeCreatorId", outsider.toString()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ASSIGNEE_NOT_IN_TEAM"));
        postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Montage", "milestoneId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());

        String task = body(postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Montage", "milestoneId", ms,
                "assigneeCreatorId", s.videographerId.toString(), "dueDate", LocalDate.now(ZoneOffset.UTC).plusDays(5).toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("TODO"))).get("id").asText();
        assertThat(notifications(s.videographer.userId(), "TASK_ASSIGNED")).isEqualTo(1);

        // seul le créateur assigné (ou la marque) change l'état
        postJson(url(s, "/tasks/" + task + "/status"), s.audio.accessToken(), Map.of("status", "DOING")).andExpect(status().isForbidden());
        postJson(url(s, "/tasks/" + task + "/status"), s.videographer.accessToken(), Map.of("status", "DOING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DOING"));
        postJson(url(s, "/tasks/" + task + "/status"), s.videographer.accessToken(), Map.of("status", "DONE")).andExpect(status().isOk());
        postJson(url(s, "/tasks/" + task + "/status"), s.videographer.accessToken(), Map.of("status", "NOPE")).andExpect(status().isBadRequest());

        // modifier tout le reste : la marque seulement
        putJson(url(s, "/tasks/" + task), s.videographer.accessToken(), Map.of("title", "Piraté")).andExpect(status().isForbidden());
        putJson(url(s, "/tasks/" + task), s.brand.accessToken(), Map.of("title", "Montage v2", "milestoneId", ms, "assigneeCreatorId", s.audioId.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assigneeCreatorId").value(s.audioId.toString()));
        assertThat(notifications(s.audio.userId(), "TASK_ASSIGNED")).isEqualTo(1);

        JsonNode m = board(s, s.brand.accessToken()).get("milestones").get(0);
        assertThat(m.get("taskCount").asInt()).isEqualTo(1);
        assertThat(m.get("doneTaskCount").asInt()).isEqualTo(1);
    }

    @Test
    void aCreatorOnlyCreatesAndDeletesItsOwnTasks() throws Exception {
        Scenario s = team();
        // l'assigné demandé par un créateur est ignoré : la tâche lui est assignée
        JsonNode mine = body(postJson(url(s, "/tasks"), s.videographer.accessToken(),
                Map.of("title", "Repérage", "assigneeCreatorId", s.audioId.toString())).andExpect(status().isCreated()));
        assertThat(mine.get("assigneeCreatorId").asText()).isEqualTo(s.videographerId.toString());
        assertThat(notifications(s.audio.userId(), "TASK_ASSIGNED")).isZero();

        String id = mine.get("id").asText();
        deleteJson(url(s, "/tasks/" + id), s.audio.accessToken()).andExpect(status().isForbidden());
        deleteJson(url(s, "/tasks/" + id), s.videographer.accessToken()).andExpect(status().isNoContent());
        String brandTask = body(postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Brief"))
                .andExpect(status().isCreated())).get("id").asText();
        deleteJson(url(s, "/tasks/" + brandTask), s.videographer.accessToken()).andExpect(status().isForbidden());
        deleteJson(url(s, "/tasks/" + brandTask), s.brand.accessToken()).andExpect(status().isNoContent());
        assertThat(board(s, s.brand.accessToken()).get("tasks")).isEmpty();
    }

    @Test
    void deletingAMilestoneKeepsItsTasksDetached() throws Exception {
        Scenario s = team();
        String ms = milestone(s, "Premier jet", null);
        postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Montage", "milestoneId", ms)).andExpect(status().isCreated());

        deleteJson(url(s, "/milestones/" + ms), s.brand.accessToken()).andExpect(status().isNoContent());

        JsonNode tasks = board(s, s.brand.accessToken()).get("tasks");
        assertThat(tasks).hasSize(1);
        assertThat(tasks.get(0).path("milestoneId").isMissingNode() || tasks.get(0).get("milestoneId").isNull()).isTrue();
    }

    @Test
    void limitsApply() throws Exception {
        Scenario s = team();
        for (int i = 0; i < 30; i++) {
            milestone(s, "Jalon " + i, null);
        }
        postJson(url(s, "/milestones"), s.brand.accessToken(), Map.of("title", "Trente et un"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MILESTONE_LIMIT_REACHED"));
    }

    // ------------------------------------------------------------------ réservation close

    @Test
    void aClosedBookingStaysReadableButNoLongerChanges() throws Exception {
        Scenario s = team();
        String ms = milestone(s, "Premier jet", null);
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));

        assertThat(board(s, s.brand.accessToken()).get("open").asBoolean()).isFalse();
        postJson(url(s, "/milestones"), s.brand.accessToken(), Map.of("title", "Tard")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        postJson(url(s, "/milestones/" + ms + "/submit"), s.videographer.accessToken(), null).andExpect(status().isConflict());
        postJson(url(s, "/tasks"), s.videographer.accessToken(), Map.of("title", "Tard")).andExpect(status().isConflict());
        getJson(url(s, "/milestones/" + ms + "/events"), s.videographer.accessToken()).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ rappels

    @Test
    void remindersAreSentOncePerDeadlineAndRearmedWhenTheDateMoves() throws Exception {
        Scenario s = team();
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        String due = milestone(s, "À rendre demain", tomorrow);
        milestone(s, "Dans un mois", tomorrow.plusDays(30));
        milestone(s, "Sans échéance", null);
        postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Tâche urgente", "dueDate", tomorrow.toString(),
                "assigneeCreatorId", s.audioId.toString())).andExpect(status().isCreated());

        projectService.sendDueReminders();

        // jalon : la marque et les deux créateurs ; tâche : le créateur assigné
        assertThat(notifications(s.brand.userId(), "PROJECT_REMINDER")).isEqualTo(1);
        assertThat(notifications(s.videographer.userId(), "PROJECT_REMINDER")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "PROJECT_REMINDER")).isEqualTo(2);

        projectService.sendDueReminders();
        assertThat(notifications(s.brand.userId(), "PROJECT_REMINDER")).as("pas de rappel en double").isEqualTo(1);

        // changer l'échéance relance le rappel ; un jalon approuvé n'est plus rappelé
        putJson(url(s, "/milestones/" + due), s.brand.accessToken(), Map.of("title", "À rendre demain", "dueDate", tomorrow.minusDays(1).toString()))
                .andExpect(status().isOk());
        projectService.sendDueReminders();
        assertThat(notifications(s.brand.userId(), "PROJECT_REMINDER")).isEqualTo(2);
    }

    // ------------------------------------------------------------------ suppression proposée seulement si permise

    @Test
    void theServerSaysWhoMayDeleteWhichTask() throws Exception {
        Scenario s = team();
        String brandTask = body(postJson(url(s, "/tasks"), s.brand.accessToken(), Map.of("title", "Brief")).andExpect(status().isCreated())).get("id").asText();
        String mine = body(postJson(url(s, "/tasks"), s.videographer.accessToken(), Map.of("title", "Repérage")).andExpect(status().isCreated())).get("id").asText();

        assertThat(flag(board(s, s.brand.accessToken()), brandTask)).isTrue();
        assertThat(flag(board(s, s.brand.accessToken()), mine)).isTrue();
        assertThat(flag(board(s, s.videographer.accessToken()), mine)).isTrue();
        assertThat(flag(board(s, s.videographer.accessToken()), brandTask)).isFalse();
        assertThat(flag(board(s, s.audio.accessToken()), mine)).isFalse();
        assertThat(flag(board(s, adminAccount().accessToken()), mine)).as("l'admin ne modifie rien").isFalse();
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));
        assertThat(flag(board(s, s.brand.accessToken()), brandTask)).as("réservation close").isFalse();
    }

    private static boolean flag(JsonNode board, String taskId) {
        for (JsonNode t : board.get("tasks")) {
            if (t.get("id").asText().equals(taskId)) {
                return t.get("canDelete").asBoolean();
            }
        }
        throw new IllegalStateException("task not found");
    }
}
