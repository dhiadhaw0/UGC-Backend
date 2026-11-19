package com.yougc.controller;

import com.yougc.dto.BriefDtos.BriefRequest;
import com.yougc.dto.BriefDtos.BriefView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.BriefStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.BriefService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/briefs")
@PreAuthorize("hasRole('BRAND')")
@Tag(name = "brief")
public class BriefController {

    private final BriefService briefs;

    public BriefController(BriefService briefs) {
        this.briefs = briefs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un brief en brouillon (les réponses peuvent être partielles)")
    public BriefView create(@Valid @RequestBody BriefRequest request) {
        return briefs.create(CurrentUser.id(), request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Sauvegarde une étape du brouillon : les champs fournis remplacent les anciens, les absents sont conservés")
    public BriefView update(@PathVariable UUID id, @Valid @RequestBody BriefRequest request) {
        return briefs.update(CurrentUser.id(), id, request);
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Soumet le brief (DRAFT → SUBMITTED) après validation de la complétude et du budget")
    public BriefView submit(@PathVariable UUID id) {
        return briefs.submit(CurrentUser.id(), id);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Un brief de la marque connectée")
    public BriefView get(@PathVariable UUID id) {
        return briefs.get(CurrentUser.id(), id);
    }

    @GetMapping
    @Operation(summary = "Briefs de la marque connectée, filtrables par statut — paginés")
    public PageResponse<BriefView> list(@RequestParam(required = false) BriefStatus status,
                                        @ParameterObject Pageable pageable) {
        return briefs.list(CurrentUser.id(), status, pageable);
    }
}
