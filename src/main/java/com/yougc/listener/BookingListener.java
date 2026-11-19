package com.yougc.listener;

import com.yougc.event.BookingEvents.BookingConfirmedEvent;
import com.yougc.event.ProposalSelectedEvent;
import com.yougc.service.BookingService;
import com.yougc.service.ChatService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Chaîne d'événements (spec section 7) :
 * ProposalSelected (équipe) → booking créé et invitations ; BookingConfirmed → chat créé avec message système.
 * Listeners synchrones : même transaction que l'événement d'origine, donc tout ou rien.
 */
@Component
public class BookingListener {

    private final BookingService bookings;
    private final ChatService chat;

    public BookingListener(BookingService bookings, ChatService chat) {
        this.bookings = bookings;
        this.chat = chat;
    }

    /**
     * Une équipe choisie devient un booking. Les propositions de campagne n'ont pas de créateurs nommés :
     * leur booking est créé explicitement par POST /bookings, qui compose l'équipe.
     */
    @EventListener
    public void onProposalSelected(ProposalSelectedEvent event) {
        if (event.kind() == ProposalSelectedEvent.Kind.TEAM) {
            bookings.createForSelectedTeam(event.briefId(), event.proposalId());
        }
    }

    @EventListener
    public void onBookingConfirmed(BookingConfirmedEvent event) {
        chat.openConversation(event.bookingId());
    }
}
