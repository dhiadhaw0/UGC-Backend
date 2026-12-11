package com.yougc.service;

import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.AdminCreatorView;
import com.yougc.entity.Creator;
import com.yougc.enums.VerificationStatus;
import com.yougc.event.CreatorVerificationDecidedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.ProfileMapper;
import com.yougc.repository.CreatorRepository;
import com.yougc.util.PageRequests;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/** Validation des créateurs par l'admin (PENDING → VERIFIED / REJECTED). */
@Service
public class CreatorVerificationService {

    private static final Logger log = LoggerFactory.getLogger(CreatorVerificationService.class);
    private static final Set<String> SORTABLE = Set.of("createdAt", "displayName");

    private final CreatorRepository creators;
    private final CreatorVerificationStateMachine stateMachine;
    private final ProfileMapper mapper;
    private final ApplicationEventPublisher events;
    private final WithholdingService withholding;

    public CreatorVerificationService(CreatorRepository creators, CreatorVerificationStateMachine stateMachine,
                                      ProfileMapper mapper, ApplicationEventPublisher events,
                                      WithholdingService withholding) {
        this.creators = creators;
        this.stateMachine = stateMachine;
        this.mapper = mapper;
        this.events = events;
        this.withholding = withholding;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminCreatorView> list(VerificationStatus status, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.ASC, "createdAt"), "id");
        return PageResponse.from(creators.findByVerificationStatus(status, safe), mapper::toAdminView);
    }

    /** Exonère un créateur de la retenue à la source (ou la rétablit) ; la décision est auditée. */
    @Transactional
    public AdminCreatorView setWithholdingExemption(UUID creatorId, boolean exempt, UUID adminUserId) {
        withholding.setExempt(adminUserId, creatorId, exempt);
        return mapper.toAdminView(creators.findById(creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId)));
    }

    @Transactional
    public AdminCreatorView decide(UUID creatorId, VerificationStatus decision, UUID adminUserId, String reason) {
        if (decision != VerificationStatus.VERIFIED && decision != VerificationStatus.REJECTED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "decision must be VERIFIED or REJECTED");
        }
        Creator creator = creators.findById(creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
        VerificationStatus from = stateMachine.transition(creator, decision);
        log.info("Creator {} verification {} -> {} by admin {}", creatorId, from, decision, adminUserId);
        events.publishEvent(new CreatorVerificationDecidedEvent(creatorId, creator.getUserId(), from, decision,
                adminUserId, reason));
        return mapper.toAdminView(creator);
    }
}
