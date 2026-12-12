package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.RetainerDtos.RetainerEndRequest;
import com.yougc.dto.RetainerDtos.RetainerProposeRequest;
import com.yougc.dto.RetainerDtos.RetainerView;
import com.yougc.enums.RetainerStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.RetainerService;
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

@RestController
@RequestMapping("/api/v1/retainers")
@Tag(name = "Retainers", description = "Engagements mensuels entre une marque et un créateur")
public class RetainerController {

    private final RetainerService retainers;

    public RetainerController(RetainerService retainers) {
        this.retainers = retainers;
    }

    @PostMapping
    @PreAuthorize("hasRole('BRAND')")
    @Operation(summary = "Propose un engagement mensuel à un créateur vérifié")
    public RetainerView proposeRetainer(@Valid @RequestBody RetainerProposeRequest request) {
        return retainers.propose(CurrentUser.actor(), request);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Mes engagements mensuels (ceux de ma marque, ou ceux qui me concernent), du plus récent au plus ancien")
    public PageResponse<RetainerView> myRetainers(@RequestParam(required = false) RetainerStatus status,
                                                  @ParameterObject Pageable pageable) {
        return retainers.mine(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/{retainerId}")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Un engagement et ses mensualités (404 pour un tiers)")
    public RetainerView retainer(@PathVariable UUID retainerId) {
        return retainers.get(CurrentUser.actor(), retainerId);
    }

    @PostMapping("/{retainerId}/accept")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le créateur accepte : l'engagement devient actif et la réservation du premier mois est créée si elle est due")
    public RetainerView acceptRetainer(@PathVariable UUID retainerId) {
        return retainers.accept(CurrentUser.actor(), retainerId);
    }

    @PostMapping("/{retainerId}/decline")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le créateur refuse la proposition")
    public RetainerView declineRetainer(@PathVariable UUID retainerId) {
        return retainers.decline(CurrentUser.actor(), retainerId);
    }

    @PostMapping("/{retainerId}/end")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Met fin à l'engagement (marque ou créateur) : plus aucune réservation ne sera créée, l'existant reste")
    public RetainerView endRetainer(@PathVariable UUID retainerId, @RequestBody(required = false) @Valid RetainerEndRequest request) {
        return retainers.end(CurrentUser.actor(), retainerId, request);
    }
}
