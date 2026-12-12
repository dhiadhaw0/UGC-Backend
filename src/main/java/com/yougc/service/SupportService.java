package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.SupportDtos.SupportMessageView;
import com.yougc.dto.SupportDtos.SupportReplyRequest;
import com.yougc.dto.SupportDtos.SupportTicketDetail;
import com.yougc.dto.SupportDtos.SupportTicketRequest;
import com.yougc.dto.SupportDtos.SupportTicketSummary;
import com.yougc.dto.UserView;
import com.yougc.entity.SupportMessage;
import com.yougc.entity.SupportTicket;
import com.yougc.enums.NotificationType;
import com.yougc.enums.SupportCategory;
import com.yougc.enums.SupportStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.SupportMessageRepository;
import com.yougc.repository.SupportTicketRepository;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Support. Un ticket est lisible par celui qui l'a ouvert et par l'équipe (admin) ; tout autre reçoit 404.
 * La médiation est un ticket lié à une réservation dont le demandeur est participant : l'équipe aide les parties
 * à s'entendre, sans toucher à l'argent (un litige reste la seule voie qui gèle ou répartit les fonds).
 */
@Service
public class SupportService {

    static final int MAX_OPEN_TICKETS = 5;
    static final int MAX_MESSAGES = 200;
    private static final Set<String> SORTS = Set.of("lastMessageAt", "createdAt");

    private final SupportTicketRepository tickets;
    private final SupportMessageRepository messages;
    private final BookingService bookings;
    private final UserService users;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public SupportService(SupportTicketRepository tickets, SupportMessageRepository messages, BookingService bookings,
                          UserService users, NotificationService notifications, AuditService audit, Clock clock) {
        this.tickets = tickets;
        this.messages = messages;
        this.bookings = bookings;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public SupportTicketDetail open(Actor actor, SupportTicketRequest request) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SUPPORT_FORBIDDEN", "The team answers tickets, it does not open them");
        }
        if (request.category() == SupportCategory.MEDIATION && request.bookingId() == null) {
            throw new BusinessRuleException("MEDIATION_NEEDS_BOOKING", "A mediation request needs a booking");
        }
        if (request.bookingId() != null) {
            bookings.requireAccess(actor, request.bookingId()); // 404 pour un tiers
        }
        if (tickets.countByRequesterIdAndStatusNot(actor.userId(), SupportStatus.CLOSED) >= MAX_OPEN_TICKETS) {
            throw new BusinessRuleException("SUPPORT_TICKET_LIMIT_REACHED",
                    "You already have " + MAX_OPEN_TICKETS + " open tickets: wait for an answer or close one");
        }
        if (request.category() == SupportCategory.MEDIATION && tickets.existsByRequesterIdAndBookingIdAndCategoryAndStatusNot(
                actor.userId(), request.bookingId(), SupportCategory.MEDIATION, SupportStatus.CLOSED)) {
            throw new ConflictException("MEDIATION_ALREADY_OPEN", "A mediation request is already open for this booking");
        }
        Instant now = clock.instant();
        SupportTicket ticket = tickets.save(new SupportTicket(actor.userId(), request.category(), request.subject().trim(),
                request.bookingId(), now));
        messages.save(new SupportMessage(ticket.getId(), actor.userId(), false, request.body().strip()));
        return detail(actor, ticket);
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportTicketSummary> mine(Actor actor, SupportStatus status, Pageable pageable) {
        Pageable page = PageRequests.sanitize(pageable, SORTS, Sort.by(Sort.Direction.DESC, "lastMessageAt"), "id");
        Page<SupportTicket> found = tickets.findMine(actor.userId(), status, page);
        return PageResponse.from(found, t -> summary(actor, t));
    }

    /** File de l'équipe : les demandes en attente de réponse, les plus anciennes d'abord. */
    @Transactional(readOnly = true)
    public PageResponse<SupportTicketSummary> inbox(Actor actor, SupportStatus status, SupportCategory category, Pageable pageable) {
        requireTeam(actor);
        Sort.Direction direction = status == SupportStatus.OPEN ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable page = PageRequests.sanitize(pageable, SORTS, Sort.by(direction, "lastMessageAt"), "id");
        return PageResponse.from(tickets.findForTeam(status, category, page), t -> summary(actor, t));
    }

    @Transactional(readOnly = true)
    public SupportTicketDetail get(Actor actor, UUID ticketId) {
        return detail(actor, readable(actor, ticketId));
    }

    @Transactional
    public SupportTicketDetail reply(Actor actor, UUID ticketId, SupportReplyRequest request) {
        SupportTicket ticket = readable(actor, ticketId);
        if (ticket.getStatus() == SupportStatus.CLOSED) {
            throw new ConflictException("SUPPORT_TICKET_CLOSED", "This ticket is closed");
        }
        if (messages.countByTicketId(ticketId) >= MAX_MESSAGES) {
            throw new BusinessRuleException("SUPPORT_TICKET_FULL", "This conversation is full: open a new ticket");
        }
        boolean staff = actor.isAdmin();
        messages.save(new SupportMessage(ticketId, actor.userId(), staff, request.body().strip()));
        ticket.onMessage(staff, clock.instant());
        if (staff) {
            notifications.notify(ticket.getRequesterId(), NotificationType.SUPPORT_REPLY, ticket.getSubject(),
                    Map.of("ticketId", ticketId.toString()));
        }
        return detail(actor, ticket);
    }

    @Transactional
    public SupportTicketDetail close(Actor actor, UUID ticketId) {
        SupportTicket ticket = readable(actor, ticketId);
        if (ticket.getStatus() != SupportStatus.CLOSED) {
            ticket.close(clock.instant());
            if (actor.isAdmin()) {
                audit.record(actor.userId(), "SUPPORT_TICKET_CLOSED", "SupportTicket", ticketId, Map.of(), Map.of());
            }
        }
        return detail(actor, ticket);
    }

    /** Seul le demandeur rouvre ; la limite de tickets ouverts s'applique de nouveau. */
    @Transactional
    public SupportTicketDetail reopen(Actor actor, UUID ticketId) {
        SupportTicket ticket = readable(actor, ticketId);
        if (!ticket.getRequesterId().equals(actor.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SUPPORT_FORBIDDEN", "Only the person who opened a ticket can reopen it");
        }
        if (ticket.getStatus() == SupportStatus.CLOSED) {
            if (tickets.countByRequesterIdAndStatusNot(actor.userId(), SupportStatus.CLOSED) >= MAX_OPEN_TICKETS) {
                throw new BusinessRuleException("SUPPORT_TICKET_LIMIT_REACHED",
                        "You already have " + MAX_OPEN_TICKETS + " open tickets: wait for an answer or close one");
            }
            ticket.reopen(clock.instant());
        }
        return detail(actor, ticket);
    }

    // ------------------------------------------------------------------ interne

    private SupportTicket readable(Actor actor, UUID ticketId) {
        SupportTicket ticket = tickets.findById(ticketId).orElseThrow(() -> new ResourceNotFoundException("ticket", ticketId));
        if (!actor.isAdmin() && !ticket.getRequesterId().equals(actor.userId())) {
            throw new ResourceNotFoundException("ticket", ticketId); // on ne révèle pas l'existence du ticket d'autrui
        }
        return ticket;
    }

    private static void requireTeam(Actor actor) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SUPPORT_FORBIDDEN", "Reserved to the support team");
        }
    }

    private SupportTicketSummary summary(Actor actor, SupportTicket t) {
        String email = null;
        com.yougc.enums.UserType type = null;
        if (actor.isAdmin()) {
            UserView requester = users.getById(t.getRequesterId());
            email = requester.email();
            type = requester.userType();
        }
        return new SupportTicketSummary(t.getId(), t.getCategory(), t.getStatus(), t.getSubject(), t.getBookingId(),
                t.getCreatedAt(), t.getLastMessageAt(), t.getLastStaffReplyAt(), email, type);
    }

    private SupportTicketDetail detail(Actor actor, SupportTicket t) {
        var list = messages.findByTicketIdOrderByCreatedAtAscIdAsc(t.getId()).stream()
                .map(m -> new SupportMessageView(m.getId(), m.getBody(), m.isStaff(), m.getAuthorId().equals(actor.userId()),
                        m.getCreatedAt()))
                .toList();
        boolean open = t.getStatus() != SupportStatus.CLOSED;
        boolean requester = t.getRequesterId().equals(actor.userId());
        return new SupportTicketDetail(summary(actor, t), list, open, open, !open && requester);
    }
}
