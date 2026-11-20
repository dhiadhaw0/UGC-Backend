package com.yougc.controller;

import com.yougc.dto.ModerationDtos.AdminReportView;
import com.yougc.dto.ModerationDtos.ResolveReportRequest;
import com.yougc.dto.PageResponse;
import com.yougc.enums.ReportStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.ModerationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** File de modération (back-office) : signalements à traiter et décisions. */
@RestController
@RequestMapping("/api/v1/admin/reports")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminModerationController {

    private final ModerationService moderation;

    public AdminModerationController(ModerationService moderation) {
        this.moderation = moderation;
    }

    @GetMapping
    @Operation(summary = "Signalements (filtre par statut : OPEN, ACTIONED, DISMISSED), avec un aperçu du contenu signalé")
    public PageResponse<AdminReportView> list(@RequestParam(required = false) ReportStatus status, @ParameterObject Pageable pageable) {
        return moderation.list(status, pageable);
    }

    @PostMapping("/{id}/resolve")
    @Operation(summary = "Rejette le signalement (DISMISS) ou retire le contenu (REMOVE_CONTENT, motif obligatoire)")
    public AdminReportView resolve(@PathVariable UUID id, @Valid @RequestBody ResolveReportRequest request) {
        return moderation.resolve(CurrentUser.id(), id, request.action(), request.note());
    }
}
