package com.yougc.service;

import com.yougc.dto.BriefDtos.BriefRequest;
import com.yougc.dto.BriefDtos.BriefView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Brief;
import com.yougc.enums.BriefStatus;
import com.yougc.event.BriefSubmittedEvent;
import com.yougc.exception.ConflictException;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.exception.RuleViolationException;
import com.yougc.exception.RuleViolationException.Violation;
import com.yougc.mapper.BriefMapper;
import com.yougc.repository.BriefRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Smart Brief (M05) : brouillon, sauvegarde par étape, soumission. Une marque ne voit et ne modifie que SES briefs
 * (un brief d'une autre marque est introuvable : 404, jamais 403).
 */
@Service
public class BriefService {

    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt", "status");

    private final BriefRepository briefs;
    private final BrandProfileService brands;
    private final BriefValidator validator;
    private final BriefStateMachine stateMachine;
    private final BriefMapper mapper;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public BriefService(BriefRepository briefs, BrandProfileService brands, BriefValidator validator,
                        BriefStateMachine stateMachine, BriefMapper mapper, ApplicationEventPublisher events,
                        Clock clock) {
        this.briefs = briefs;
        this.brands = brands;
        this.validator = validator;
        this.stateMachine = stateMachine;
        this.mapper = mapper;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public BriefView create(UUID userId, BriefRequest request) {
        Brief brief = new Brief(brands.brandIdOf(userId));
        merge(brief, request);
        failIfInvalid(validator.validateConsistency(brief), "BRIEF_INVALID", "The brief answers are inconsistent");
        return mapper.toView(briefs.saveAndFlush(brief));
    }

    /** Sauvegarde d'une étape : les champs fournis remplacent les anciens, les absents sont conservés. */
    @Transactional
    public BriefView update(UUID userId, UUID briefId, BriefRequest request) {
        Brief brief = owned(userId, briefId);
        if (brief.getStatus() != BriefStatus.DRAFT) {
            throw new ConflictException("BRIEF_NOT_EDITABLE", "Only a DRAFT brief can be edited (status: " + brief.getStatus() + ")");
        }
        merge(brief, request);
        failIfInvalid(validator.validateConsistency(brief), "BRIEF_INVALID", "The brief answers are inconsistent");
        briefs.flush();
        return mapper.toView(brief);
    }

    @Transactional
    public BriefView submit(UUID userId, UUID briefId) {
        Brief brief = owned(userId, briefId);
        if (!stateMachine.canTransition(brief.getStatus(), BriefStatus.SUBMITTED)) {
            throw new IllegalStateTransitionException("Brief", brief.getStatus(), BriefStatus.SUBMITTED);
        }
        failIfInvalid(validator.validateForSubmission(brief, LocalDate.now(clock)), "BRIEF_INVALID",
                "The brief cannot be submitted: please fix the listed fields");
        stateMachine.transition(brief, BriefStatus.SUBMITTED);
        briefs.flush();
        events.publishEvent(new BriefSubmittedEvent(brief.getId(), brief.getBrandId()));
        return mapper.toView(brief);
    }

    @Transactional(readOnly = true)
    public BriefView get(UUID userId, UUID briefId) {
        return mapper.toView(owned(userId, briefId));
    }

    @Transactional(readOnly = true)
    public PageResponse<BriefView> list(UUID userId, BriefStatus status, Pageable pageable) {
        UUID brandId = brands.brandIdOf(userId);
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Brief> page = status == null
                ? briefs.findByBrandId(brandId, safe)
                : briefs.findByBrandIdAndStatus(brandId, status, safe);
        return PageResponse.from(page, mapper::toView);
    }

    private Brief owned(UUID userId, UUID briefId) {
        return briefs.findByIdAndBrandId(briefId, brands.brandIdOf(userId))
                .orElseThrow(() -> new ResourceNotFoundException("brief", briefId));
    }

    private static void merge(Brief brief, BriefRequest r) {
        brief.mergeAnswers(r.productionTypeId(), r.objective(), r.style(), r.location(), r.timelineStart(),
                r.timelineEnd(), r.budgetTier(), Currencies.checkedAmount(r.budgetAmount(), Currencies.PLATFORM), r.campaignSize(), r.bookingMode());
    }

    private static void failIfInvalid(List<Violation> violations, String code, String message) {
        if (!violations.isEmpty()) {
            throw new RuleViolationException(code, message, violations);
        }
    }
}
