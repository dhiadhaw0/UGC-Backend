package com.yougc.controller;

import com.yougc.dto.MatchingDtos.AdminBriefView;
import com.yougc.dto.MatchingDtos.CuratedTeamRequest;
import com.yougc.dto.MatchingDtos.TeamView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.service.AdminBriefService;
import com.yougc.service.MatchingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/briefs")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminBriefController {

    private final AdminBriefService adminBriefs;
    private final MatchingService matching;

    public AdminBriefController(AdminBriefService adminBriefs, MatchingService matching) {
        this.adminBriefs = adminBriefs;
        this.matching = matching;
    }

    @GetMapping
    @Operation(summary = "Briefs à traiter, filtrables par statut et mode de réservation (ex. SUBMITTED + CURATED)")
    public PageResponse<AdminBriefView> list(@RequestParam(required = false) BriefStatus status,
                                             @RequestParam(required = false) BookingMode bookingMode,
                                             @ParameterObject Pageable pageable) {
        return adminBriefs.list(status, bookingMode, pageable);
    }

    @PostMapping("/{briefId}/curated-teams")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "CURATED : crée une équipe sur mesure (avec moodboard) pour un brief en mode CURATED")
    public TeamView createCurated(@PathVariable UUID briefId, @Valid @RequestBody CuratedTeamRequest request) {
        return matching.createCurated(briefId, request);
    }
}
