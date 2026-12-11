package com.yougc.service;

import com.yougc.dto.ContractDtos.ContractTemplateRequest;
import com.yougc.dto.ContractDtos.ContractTemplateView;
import com.yougc.entity.ContractTemplate;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.ContractTemplateRepository;
import com.yougc.util.ContractRenderer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Modèles de contrat : lecture des modèles actifs (marques), administration (admin, avec journal d'audit). */
@Service
public class ContractTemplateService {

    private final ContractTemplateRepository templates;
    private final AuditService audit;
    private final Clock clock;

    public ContractTemplateService(ContractTemplateRepository templates, AuditService audit, Clock clock) {
        this.templates = templates;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ContractTemplateView> active() {
        return templates.findByActiveTrueOrderByCodeAscLanguageAsc().stream().map(ContractTemplateService::view).toList();
    }

    @Transactional(readOnly = true)
    public List<ContractTemplateView> all() {
        return templates.findAllByOrderByCodeAscLanguageAsc().stream().map(ContractTemplateService::view).toList();
    }

    @Transactional
    public ContractTemplateView create(UUID adminId, ContractTemplateRequest request) {
        checkVariables(request.body());
        if (templates.existsByCodeAndLanguage(request.code(), request.language())) {
            throw new ConflictException("TEMPLATE_ALREADY_EXISTS", "A template with this code and language already exists");
        }
        ContractTemplate t = new ContractTemplate(request.code(), request.language(), request.title().trim(), request.body());
        t.update(request.title().trim(), request.body(), request.active());
        templates.save(t);
        audit.record(adminId, "CONTRACT_TEMPLATE_CREATED", "ContractTemplate", t.getId(), Map.of(),
                Map.of("code", t.getCode(), "language", t.getLanguage(), "active", t.isActive()));
        return view(t);
    }

    /** Modifie le texte d'un modèle. Les contrats déjà proposés ou signés gardent leur propre texte gelé. */
    @Transactional
    public ContractTemplateView update(UUID adminId, UUID id, ContractTemplateRequest request) {
        checkVariables(request.body());
        ContractTemplate t = templates.findById(id).orElseThrow(() -> new ResourceNotFoundException("contract template", id));
        Map<String, Object> before = Map.of("title", t.getTitle(), "active", t.isActive());
        t.update(request.title().trim(), request.body(), request.active());
        templates.flush();
        audit.record(adminId, "CONTRACT_TEMPLATE_UPDATED", "ContractTemplate", id, before,
                Map.of("title", t.getTitle(), "active", t.isActive()));
        return view(t);
    }

    @Transactional
    public void delete(UUID adminId, UUID id) {
        ContractTemplate t = templates.findById(id).orElseThrow(() -> new ResourceNotFoundException("contract template", id));
        t.markDeleted(clock.instant());
        audit.record(adminId, "CONTRACT_TEMPLATE_DELETED", "ContractTemplate", id, Map.of("code", t.getCode()), Map.of());
    }

    private static void checkVariables(String body) {
        List<String> unknown = ContractRenderer.unknownVariables(body);
        if (!unknown.isEmpty()) {
            throw new BusinessRuleException("TEMPLATE_UNKNOWN_VARIABLE", "Unknown variable(s): " + String.join(", ", unknown));
        }
    }

    static ContractTemplateView view(ContractTemplate t) {
        return new ContractTemplateView(t.getId(), t.getCode(), t.getLanguage(), t.getTitle(), t.getBody(), t.isActive());
    }
}
