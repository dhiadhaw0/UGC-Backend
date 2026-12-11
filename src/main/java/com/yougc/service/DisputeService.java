package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.AdminDtos.DisputeView;
import com.yougc.dto.AdminDtos.ResolveDisputeRequest;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Dispute;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.DisputeStatus;
import com.yougc.event.DeliveryEvents.DisputeOpenedEvent;
import com.yougc.event.DeliveryEvents.DisputeResolvedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.DisputeRepository;
import com.yougc.util.PageRequests;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Litiges : un participant ouvre un litige (le booking passe DISPUTED, les fonds sont gelés), l'admin tranche
 * (marque, créateur ou partage) ; la décision déclenche remboursement et/ou libération, tracée dans audit_logs.
 */
@Service
public class DisputeService {

    private static final Set<DisputeStatus> OPEN = EnumSet.of(DisputeStatus.OPEN, DisputeStatus.UNDER_REVIEW);
    private static final Set<String> SORTABLE = Set.of("createdAt", "status");

    private final DisputeRepository disputes;
    private final DisputeStateMachine machine;
    private final BookingService bookings;
    private final EscrowService escrow;
    private final AuditService audit;
    private final CampaignDisputeService campaignDisputes;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public DisputeService(DisputeRepository disputes, DisputeStateMachine machine, BookingService bookings,
                          EscrowService escrow, AuditService audit, CampaignDisputeService campaignDisputes,
                          ApplicationEventPublisher events, Clock clock) {
        this.disputes = disputes;
        this.machine = machine;
        this.bookings = bookings;
        this.escrow = escrow;
        this.audit = audit;
        this.campaignDisputes = campaignDisputes;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public DisputeView open(Actor actor, UUID bookingId, String reason) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand or a creator of the booking opens a dispute");
        }
        bookings.requireAccess(actor, bookingId);
        if (actor.isCreator() && !bookings.participantsOf(bookingId).creatorUserIds().contains(actor.userId())) {
            throw new ResourceNotFoundException("booking", bookingId);
        }
        if (disputes.existsByBookingIdAndStatusIn(bookingId, OPEN)) {
            throw new ConflictException("DISPUTE_ALREADY_OPEN", "A dispute is already open on this booking");
        }
        bookings.markDisputed(bookingId, actor.userId(), "Dispute opened"); // 409 hors IN_PROGRESS / DELIVERED
        Dispute saved = disputes.saveAndFlush(new Dispute(bookingId, actor.userId(), reason));
        events.publishEvent(new DisputeOpenedEvent(saved.getId(), bookingId, actor.userId()));
        return view(saved);
    }

    /** Litiges d'un booking, du plus récent au plus ancien : visibles par la marque, les créateurs de l'équipe et l'admin. */
    @Transactional(readOnly = true)
    public List<DisputeView> listForBooking(Actor actor, UUID bookingId) {
        bookings.requireAccess(actor, bookingId);
        if (actor.isCreator() && !bookings.participantsOf(bookingId).creatorUserIds().contains(actor.userId())) {
            throw new ResourceNotFoundException("booking", bookingId);
        }
        return disputes.findByBookingIdOrderByCreatedAtDesc(bookingId).stream().map(this::view).toList();
    }

    /** L'admin prend le litige en charge (OPEN → UNDER_REVIEW). */
    @Transactional
    public DisputeView takeUnderReview(Actor admin, UUID disputeId) {
        Dispute dispute = lock(disputeId);
        DisputeStatus before = machine.transition(dispute, DisputeStatus.UNDER_REVIEW);
        audit.record(admin.userId(), "DISPUTE_UNDER_REVIEW", "Dispute", disputeId,
                Map.of("status", before.name()), Map.of("status", DisputeStatus.UNDER_REVIEW.name()));
        return view(dispute);
    }

    @Transactional
    public DisputeView resolve(Actor admin, UUID disputeId, ResolveDisputeRequest request) {
        if (request.decision() == DisputeDecision.SPLIT && request.brandSharePercent() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "brandSharePercent is required for a SPLIT decision");
        }
        Dispute dispute = lock(disputeId);
        DisputeStatus before = machine.transition(dispute, DisputeStateMachine.statusOf(request.decision()));
        dispute.recordResolution(request.resolution(), admin.userId(), clock.instant());
        disputes.flush();

        if (dispute.getCampaignCreatorId() != null) {
            // litige d'un créateur de campagne : seule sa part est réglée, le dispute est déjà hors des statuts ouverts
            campaignDisputes.settle(dispute, request.decision(), request.brandSharePercent(), admin.userId());
        } else {
            // Le booking sort de DISPUTED d'abord (les fonds ne se libèrent pas sur un booking gelé), puis le séquestre est réglé.
            BookingStatus target = request.decision() == DisputeDecision.BRAND ? BookingStatus.CANCELLED : BookingStatus.COMPLETED;
            bookings.settleDisputedBooking(dispute.getBookingId(), target, admin.userId(), "Dispute resolved: " + request.decision());
            escrow.settleDispute(disputeId, dispute.getBookingId(), request.decision(), request.brandSharePercent(), admin.userId());
        }

        audit.record(admin.userId(), "DISPUTE_RESOLVED", "Dispute", disputeId, Map.of("status", before.name()),
                request.brandSharePercent() == null
                        ? Map.of("status", dispute.getStatus().name(), "decision", request.decision().name())
                        : Map.of("status", dispute.getStatus().name(), "decision", request.decision().name(),
                        "brandSharePercent", request.brandSharePercent().toPlainString()));
        if (dispute.getBookingId() != null) {
            events.publishEvent(new DisputeResolvedEvent(disputeId, dispute.getBookingId(), request.decision()));
        }
        return view(dispute);
    }

    @Transactional(readOnly = true)
    public PageResponse<DisputeView> list(Set<DisputeStatus> statuses, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Set<DisputeStatus> filter = statuses == null || statuses.isEmpty() ? EnumSet.allOf(DisputeStatus.class) : statuses;
        return PageResponse.from(disputes.findByStatusIn(filter, safe), this::view);
    }

    private Dispute lock(UUID id) {
        return disputes.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("dispute", id));
    }

    private DisputeView view(Dispute d) {
        return toView(d);
    }

    static DisputeView toView(Dispute d) {
        return new DisputeView(d.getId(), d.getBookingId(), d.getOpenedBy(), d.getReason(), d.getStatus(),
                d.getResolution(), d.getResolvedAt(), d.getCreatedAt(), d.getCampaignCreatorId());
    }
}
