package com.yougc.support;

import com.yougc.event.BookingEvents;
import com.yougc.event.ChatMessageSentEvent;
import com.yougc.event.PaymentEvents;
import com.yougc.event.ProposalSelectedEvent;
import org.springframework.context.event.EventListener;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Enregistre les événements applicatifs publiés (thread-safe : utilisable avec des requêtes concurrentes). */
public class TestEvents {

    private final List<Object> recorded = new CopyOnWriteArrayList<>();

    @EventListener
    void on(BookingEvents.BookingCreatedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(BookingEvents.MembersAcceptedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(BookingEvents.BookingConfirmedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(BookingEvents.CreatorDeclinedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(BookingEvents.BookingCancelledEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(PaymentEvents.PaymentEscrowedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(PaymentEvents.EscrowReleasedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(PaymentEvents.PaymentRefundedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(ProposalSelectedEvent e) {
        recorded.add(e);
    }

    @EventListener
    void on(ChatMessageSentEvent e) {
        recorded.add(e);
    }

    public <T> List<T> of(Class<T> type) {
        return recorded.stream().filter(type::isInstance).map(type::cast).toList();
    }

    public void clear() {
        recorded.clear();
    }
}
