package com.yougc.listener;

import com.yougc.event.BookingEvents.BookingConfirmedEvent;
import com.yougc.service.DeliveryService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** BookingConfirmed → une livraison (PENDING) est préparée pour chaque créateur de l'équipe. */
@Component
public class DeliveryListener {

    private final DeliveryService deliveries;

    public DeliveryListener(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @EventListener
    public void onBookingConfirmed(BookingConfirmedEvent event) {
        deliveries.createForBooking(event.bookingId());
    }
}
