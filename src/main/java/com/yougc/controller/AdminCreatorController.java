package com.yougc.controller;

import com.yougc.dto.Commands.VerifyCreatorRequest;
import com.yougc.dto.Commands.WithholdingExemptionRequest;
import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.AdminCreatorView;
import com.yougc.enums.VerificationStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.CreatorVerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/creators")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminCreatorController {

    private final CreatorVerificationService verification;

    public AdminCreatorController(CreatorVerificationService verification) {
        this.verification = verification;
    }

    @GetMapping
    @Operation(summary = "Liste des créateurs par statut de vérification (PENDING par défaut)")
    public PageResponse<AdminCreatorView> list(@RequestParam(defaultValue = "PENDING") VerificationStatus status,
                                               @ParameterObject Pageable pageable) {
        return verification.list(status, pageable);
    }

    @PostMapping("/{id}/verify")
    @Operation(summary = "Valide (VERIFIED) ou rejette (REJECTED) un créateur")
    public AdminCreatorView verify(@PathVariable UUID id, @Valid @RequestBody VerifyCreatorRequest request) {
        return verification.decide(id, request.decision(), CurrentUser.id(), request.reason());
    }

    @PutMapping("/{id}/withholding-exemption")
    @Operation(summary = "Exonère un créateur de la retenue à la source (ou la rétablit)")
    public AdminCreatorView setWithholdingExemption(@PathVariable UUID id,
                                                    @Valid @RequestBody WithholdingExemptionRequest request) {
        return verification.setWithholdingExemption(id, request.exempt(), CurrentUser.id());
    }
}
