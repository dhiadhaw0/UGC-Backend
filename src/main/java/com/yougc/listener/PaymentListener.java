package com.yougc.listener;

import com.yougc.event.BookingEvents.BookingCancelledEvent;
import com.yougc.event.PaymentEvents.PaymentEscrowedEvent;
import com.yougc.service.BookingService;
import com.yougc.service.EscrowService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Chaîne d'événements : PaymentEscrowed → BookingConfirmed (puis chat créé) ; BookingCancelled → remboursement.
 * Listeners synchrones : le même commit couvre le webhook, la mise en séquestre et la confirmation du booking.
 */
@Component
public class PaymentListener {

    private final BookingService bookings;
    private final EscrowService escrow;

    public PaymentListener(BookingService bookings, EscrowService escrow) {
        this.bookings = bookings;
        this.escrow = escrow;
    }

    @EventListener
    public void onPaymentEscrowed(PaymentEscrowedEvent event) {
        bookings.confirm(event.bookingId(), null);
    }

    @EventListener
    public void onBookingCancelled(BookingCancelledEvent event) {
        escrow.onBookingCancelled(event.bookingId());
    }
}
