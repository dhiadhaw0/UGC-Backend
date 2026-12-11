package com.yougc.controller;

import com.yougc.dto.ContractDtos.ContractTemplateRequest;
import com.yougc.dto.ContractDtos.ContractTemplateView;
import com.yougc.security.CurrentUser;
import com.yougc.service.ContractTemplateService;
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

/** Modèles de contrat : lecture pour les marques, administration pour l'admin (journal d'audit). */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "contract templates")
public class ContractTemplateController {

    private final ContractTemplateService templates;

    public ContractTemplateController(ContractTemplateService templates) {
        this.templates = templates;
    }

    @GetMapping("/contract-templates")
    @PreAuthorize("hasAnyRole('BRAND','ADMIN')")
    @Operation(summary = "Modèles de contrat actifs (texte avec variables), par code et langue")
    public List<ContractTemplateView> activeContractTemplates() {
        return templates.active();
    }

    @GetMapping("/admin/contract-templates")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tous les modèles de contrat, actifs ou non")
    public List<ContractTemplateView> adminContractTemplates() {
        return templates.all();
    }

    @PostMapping("/admin/contract-templates")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un modèle (422 TEMPLATE_UNKNOWN_VARIABLE si une variable {{...}} est inconnue)")
    public ContractTemplateView createContractTemplate(@Valid @RequestBody ContractTemplateRequest request) {
        return templates.create(CurrentUser.id(), request);
    }

    @PutMapping("/admin/contract-templates/{templateId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Modifie un modèle : les contrats déjà proposés ou signés gardent leur texte gelé")
    public ContractTemplateView updateContractTemplate(@PathVariable UUID templateId, @Valid @RequestBody ContractTemplateRequest request) {
        return templates.update(CurrentUser.id(), templateId, request);
    }

    @DeleteMapping("/admin/contract-templates/{templateId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un modèle (les contrats existants ne sont pas touchés)")
    public void deleteContractTemplate(@PathVariable UUID templateId) {
        templates.delete(CurrentUser.id(), templateId);
    }
}
