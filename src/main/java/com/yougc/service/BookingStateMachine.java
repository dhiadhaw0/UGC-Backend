package com.yougc.service;

import com.yougc.entity.Booking;
import com.yougc.entity.BookingStatusHistory;
import com.yougc.enums.BookingStatus;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.repository.BookingStatusHistoryRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Seule classe autorisée à changer le statut d'un booking (spec section 6) ; chaque changement écrit une ligne
 * dans {@code booking_status_history}.
 * <pre>
 * PENDING → CONFIRMED → IN_PROGRESS → DELIVERED → COMPLETED
 * CANCELLED depuis PENDING ou CONFIRMED ; DISPUTED depuis IN_PROGRESS ou DELIVERED
 * DISPUTED → COMPLETED (litige tranché pour le créateur ou partagé) ou CANCELLED (tranché pour la marque)
 * </pre>
 */
@Component
public class BookingStateMachine {

    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED = Map.of(
            BookingStatus.PENDING, Set.of(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED, Set.of(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
            BookingStatus.IN_PROGRESS, Set.of(BookingStatus.DELIVERED, BookingStatus.DISPUTED),
            BookingStatus.DELIVERED, Set.of(BookingStatus.COMPLETED, BookingStatus.DISPUTED),
            BookingStatus.COMPLETED, Set.of(),
            BookingStatus.CANCELLED, Set.of(),
            BookingStatus.DISPUTED, Set.of(BookingStatus.COMPLETED, BookingStatus.CANCELLED));

    private final BookingStatusHistoryRepository history;
    private final Clock clock;

    public BookingStateMachine(BookingStatusHistoryRepository history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    public boolean canTransition(BookingStatus from, BookingStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** Écrit l'historique de création (null → PENDING). */
    public void recordCreation(Booking booking, UUID changedBy, String reason) {
        history.save(new BookingStatusHistory(booking.getId(), null, booking.getStatus(), changedBy, reason, clock.instant()));
    }

    /**
     * @param changedBy utilisateur à l'origine du changement (null = système)
     * @return l'ancien statut
     */
    public BookingStatus transition(Booking booking, BookingStatus to, UUID changedBy, String reason) {
        BookingStatus from = booking.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Booking", from, to);
        }
        booking.applyStatus(to);
        history.save(new BookingStatusHistory(booking.getId(), from, to, changedBy, reason, clock.instant()));
        return from;
    }
}
