package com.yougc.controller;

import com.yougc.dto.AdminDtos.DisputeView;
import com.yougc.dto.AdminDtos.OpenDisputeRequest;
import com.yougc.security.CurrentUser;
import com.yougc.service.CampaignDisputeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Litige sur la part d'un créateur de campagne (la décision appartient à l'administrateur : POST /admin/disputes/{id}/resolve). */
@RestController
@RequestMapping("/api/v1/ugc/campaign-creators")
@Tag(name = "ugc")
public class UgcDisputeController {

    private final CampaignDisputeService disputes;

    public UgcDisputeController(CampaignDisputeService disputes) {
        this.disputes = disputes;
    }

    @GetMapping("/{id}/disputes")
    @Operation(summary = "Litiges sur la part d'un créateur, du plus récent au plus ancien (marque de la campagne, créateur concerné, admin)")
    public List<DisputeView> campaignCreatorDisputes(@PathVariable UUID id) {
        return disputes.listFor(CurrentUser.actor(), id);
    }

    @PostMapping("/{id}/disputes")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ouvre un litige sur la part d'un créateur (marque de la campagne ou créateur concerné) : cette part est gelée")
    public DisputeView open(@PathVariable UUID id, @Valid @RequestBody OpenDisputeRequest request) {
        return disputes.open(CurrentUser.actor(), id, request.reason());
    }
}
