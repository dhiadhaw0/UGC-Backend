package com.yougc.controller;

import com.yougc.dto.ModerationDtos.ReportRequest;
import com.yougc.dto.ModerationDtos.ReportView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ModerationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Signalement de contenu par les utilisateurs (la décision appartient à la modération, voir /admin/reports). */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "moderation")
public class ReportController {

    private final ModerationService moderation;

    public ReportController(ModerationService moderation) {
        this.moderation = moderation;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Signale un message de mes conversations ou un élément de portfolio")
    public ReportView report(@Valid @RequestBody ReportRequest request) {
        return moderation.report(CurrentUser.id(), request.targetType(), request.targetId(), request.reason(), request.details());
    }

    @GetMapping("/mine")
    @Operation(summary = "Mes signalements et leur état")
    public List<ReportView> mine() {
        return moderation.mine(CurrentUser.id());
    }
}
