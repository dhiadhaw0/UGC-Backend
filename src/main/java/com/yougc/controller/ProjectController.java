package com.yougc.controller;

import com.yougc.dto.ProjectDtos.MilestoneEventView;
import com.yougc.dto.ProjectDtos.MilestoneNoteRequest;
import com.yougc.dto.ProjectDtos.MilestoneRequest;
import com.yougc.dto.ProjectDtos.MilestoneRequiredNoteRequest;
import com.yougc.dto.ProjectDtos.MilestoneView;
import com.yougc.dto.ProjectDtos.ProjectBoardView;
import com.yougc.dto.ProjectDtos.ProjectTaskRequest;
import com.yougc.dto.ProjectDtos.ProjectTaskStatusRequest;
import com.yougc.dto.ProjectDtos.ProjectTaskView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Tableau de projet d'une réservation (jalons, tâches, fil de validation). */
@RestController
@RequestMapping("/api/v1/bookings/{bookingId}/project")
@Tag(name = "project board")
public class ProjectController {

    private final ProjectService project;

    public ProjectController(ProjectService project) {
        this.project = project;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Tableau de projet : jalons, tâches et si la réservation est encore modifiable (404 pour un tiers)")
    public ProjectBoardView projectBoard(@PathVariable UUID bookingId) {
        return project.board(CurrentUser.actor(), bookingId);
    }

    @PostMapping("/milestones")
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un jalon (marque ; 30 au plus ; 409 PROJECT_CLOSED si la réservation est close)")
    public MilestoneView createMilestone(@PathVariable UUID bookingId, @Valid @RequestBody MilestoneRequest request) {
        return project.createMilestone(CurrentUser.actor(), bookingId, request);
    }

    @PutMapping("/milestones/{milestoneId}")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Modifie un jalon (marque ; 409 MILESTONE_LOCKED une fois approuvé)")
    public MilestoneView updateMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId,
                                         @Valid @RequestBody MilestoneRequest request) {
        return project.updateMilestone(CurrentUser.actor(), bookingId, milestoneId, request);
    }

    @DeleteMapping("/milestones/{milestoneId}")
    @PreAuthorize("hasRole('BRAND')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un jalon non approuvé (ses tâches restent, détachées)")
    public void deleteMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId) {
        project.deleteMilestone(CurrentUser.actor(), bookingId, milestoneId);
    }

    @PostMapping("/milestones/{milestoneId}/start")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Démarre un jalon prévu (PLANNED → IN_PROGRESS)")
    public MilestoneView startMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId) {
        return project.startMilestone(CurrentUser.actor(), bookingId, milestoneId);
    }

    @PostMapping("/milestones/{milestoneId}/submit")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Un créateur de l'équipe soumet le jalon à la marque (message facultatif)")
    public MilestoneView submitMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId,
                                         @Valid @RequestBody(required = false) MilestoneNoteRequest request) {
        return project.submitMilestone(CurrentUser.actor(), bookingId, milestoneId, request);
    }

    @PostMapping("/milestones/{milestoneId}/approve")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque approuve un jalon soumis : il est ensuite verrouillé")
    public MilestoneView approveMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId,
                                          @Valid @RequestBody(required = false) MilestoneNoteRequest request) {
        return project.approveMilestone(CurrentUser.actor(), bookingId, milestoneId, request);
    }

    @PostMapping("/milestones/{milestoneId}/request-changes")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "La marque demande des changements sur un jalon soumis (message obligatoire)")
    public MilestoneView requestMilestoneChanges(@PathVariable UUID bookingId, @PathVariable UUID milestoneId,
                                                 @Valid @RequestBody MilestoneRequiredNoteRequest request) {
        return project.requestMilestoneChanges(CurrentUser.actor(), bookingId, milestoneId, request);
    }

    @GetMapping("/milestones/{milestoneId}/events")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR','ADMIN')")
    @Operation(summary = "Fil de validation d'un jalon : soumissions, décisions et commentaires, dans l'ordre")
    public List<MilestoneEventView> milestoneEvents(@PathVariable UUID bookingId, @PathVariable UUID milestoneId) {
        return project.milestoneEvents(CurrentUser.actor(), bookingId, milestoneId);
    }

    @PostMapping("/milestones/{milestoneId}/comments")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ajoute un commentaire au fil d'un jalon")
    public MilestoneEventView commentMilestone(@PathVariable UUID bookingId, @PathVariable UUID milestoneId,
                                               @Valid @RequestBody MilestoneRequiredNoteRequest request) {
        return project.commentMilestone(CurrentUser.actor(), bookingId, milestoneId, request);
    }

    @PostMapping("/tasks")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée une tâche (la marque l'assigne à un membre de l'équipe ; un créateur ne crée que les siennes ; 200 au plus)")
    public ProjectTaskView createProjectTask(@PathVariable UUID bookingId, @Valid @RequestBody ProjectTaskRequest request) {
        return project.createTask(CurrentUser.actor(), bookingId, request);
    }

    @PutMapping("/tasks/{taskId}")
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Modifie une tâche (marque)")
    public ProjectTaskView updateProjectTask(@PathVariable UUID bookingId, @PathVariable UUID taskId,
                                             @Valid @RequestBody ProjectTaskRequest request) {
        return project.updateTask(CurrentUser.actor(), bookingId, taskId, request);
    }

    @PostMapping("/tasks/{taskId}/status")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Change l'état d'une tâche (marque, ou créateur à qui elle est assignée)")
    public ProjectTaskView setProjectTaskStatus(@PathVariable UUID bookingId, @PathVariable UUID taskId,
                                                @Valid @RequestBody ProjectTaskStatusRequest request) {
        return project.setTaskStatus(CurrentUser.actor(), bookingId, taskId, request.status());
    }

    @DeleteMapping("/tasks/{taskId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime une tâche (marque, ou créateur qui l'a créée)")
    public void deleteProjectTask(@PathVariable UUID bookingId, @PathVariable UUID taskId) {
        project.deleteTask(CurrentUser.actor(), bookingId, taskId);
    }
}
