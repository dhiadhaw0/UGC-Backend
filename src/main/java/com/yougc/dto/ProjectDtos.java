package com.yougc.dto;

import com.yougc.enums.MilestoneEventKind;
import com.yougc.enums.MilestoneStatus;
import com.yougc.enums.ProjectTaskStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Tableau de projet d'une réservation : jalons, tâches et fil de validation. */
public final class ProjectDtos {

    private ProjectDtos() {
    }

    /** {@code open} faux = réservation annulée, terminée ou en litige : le tableau se lit mais ne se modifie plus. */
    public record ProjectBoardView(UUID bookingId, boolean open, List<MilestoneView> milestones,
                                   List<ProjectTaskView> tasks) {
    }

    public record MilestoneView(UUID id, String title, String description, LocalDate dueDate, MilestoneStatus status,
                                int taskCount, int doneTaskCount, int eventCount, Instant createdAt) {
    }

    /** {@code canDelete} : calculé par le serveur pour le lecteur (la marque, ou l'auteur de la tâche). */
    public record ProjectTaskView(UUID id, UUID milestoneId, String title, String description,
                                  UUID assigneeCreatorId, String assigneeName, LocalDate dueDate,
                                  ProjectTaskStatus status, boolean canDelete, Instant createdAt) {
    }

    /** {@code authorRole} : BRAND ou CREATOR. */
    public record MilestoneEventView(UUID id, MilestoneEventKind kind, String message, String authorName,
                                     String authorRole, Instant createdAt) {
    }

    public record MilestoneRequest(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 1000) String description,
            LocalDate dueDate) {
    }

    /** Message facultatif (soumission, approbation). */
    public record MilestoneNoteRequest(@Size(max = 1000) String message) {
    }

    /** Message obligatoire (demande de changements, commentaire). */
    public record MilestoneRequiredNoteRequest(@NotBlank @Size(max = 1000) String message) {
    }

    public record ProjectTaskRequest(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 1000) String description,
            UUID milestoneId,
            UUID assigneeCreatorId,
            LocalDate dueDate) {
    }

    public record ProjectTaskStatusRequest(@NotNull ProjectTaskStatus status) {
    }
}
