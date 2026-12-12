package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.SupportDtos.SupportReplyRequest;
import com.yougc.dto.SupportDtos.SupportTicketDetail;
import com.yougc.dto.SupportDtos.SupportTicketRequest;
import com.yougc.dto.SupportDtos.SupportTicketSummary;
import com.yougc.enums.SupportCategory;
import com.yougc.enums.SupportStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.SupportService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Support : tickets d'aide, médiation et fil de messages avec l'équipe. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "support")
public class SupportController {

    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    @PostMapping("/support/tickets")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ouvre un ticket (une médiation exige une réservation dont on est participant ; 5 tickets ouverts au plus)")
    public SupportTicketDetail openSupportTicket(@Valid @RequestBody SupportTicketRequest request) {
        return support.open(CurrentUser.actor(), request);
    }

    @GetMapping("/support/tickets")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Mes tickets, du plus récemment actif au plus ancien")
    public PageResponse<SupportTicketSummary> mySupportTickets(@RequestParam(required = false) SupportStatus status,
                                                               @ParameterObject Pageable pageable) {
        return support.mine(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/support/tickets/{ticketId}")
    @Operation(summary = "Un ticket et son fil de messages (le mien, ou n'importe lequel pour l'équipe)")
    public SupportTicketDetail supportTicket(@PathVariable UUID ticketId) {
        return support.get(CurrentUser.actor(), ticketId);
    }

    @PostMapping("/support/tickets/{ticketId}/messages")
    @Operation(summary = "Écrit dans le ticket (un message de l'équipe notifie le demandeur ; 409 SUPPORT_TICKET_CLOSED si fermé)")
    public SupportTicketDetail replyToSupportTicket(@PathVariable UUID ticketId, @Valid @RequestBody SupportReplyRequest request) {
        return support.reply(CurrentUser.actor(), ticketId, request);
    }

    @PostMapping("/support/tickets/{ticketId}/close")
    @Operation(summary = "Ferme le ticket (le demandeur ou l'équipe)")
    public SupportTicketDetail closeSupportTicket(@PathVariable UUID ticketId) {
        return support.close(CurrentUser.actor(), ticketId);
    }

    @PostMapping("/support/tickets/{ticketId}/reopen")
    @PreAuthorize("hasAnyRole('BRAND','CREATOR')")
    @Operation(summary = "Rouvre mon ticket fermé")
    public SupportTicketDetail reopenSupportTicket(@PathVariable UUID ticketId) {
        return support.reopen(CurrentUser.actor(), ticketId);
    }

    @GetMapping("/admin/support/tickets")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "File de l'équipe : les tickets en attente de réponse d'abord (filtrables par état et sujet)")
    public PageResponse<SupportTicketSummary> adminSupportTickets(@RequestParam(required = false) SupportStatus status,
                                                                  @RequestParam(required = false) SupportCategory category,
                                                                  @ParameterObject Pageable pageable) {
        return support.inbox(CurrentUser.actor(), status, category, pageable);
    }
}
