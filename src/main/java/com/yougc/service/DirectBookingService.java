package com.yougc.service;

import com.yougc.entity.Booking;
import com.yougc.entity.BookingMember;
import com.yougc.enums.BookingSource;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.exception.BusinessRuleException;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.BookingRepository;
import com.yougc.util.Currencies;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Réservation directe : un seul créateur, au prix convenu. Point d'arrivée commun des missions (candidature
 * retenue), des services au forfait (commande) et des devis (offre acceptée). Le créateur a déjà donné son accord en
 * postulant, en publiant sa formule ou en chiffrant : il est donc créé {@code ACCEPTED}, et la marque n'a plus qu'à
 * payer. Le séquestre, la livraison, le chat, les avis et les litiges sont ceux de toute réservation.
 */
@Service
public class DirectBookingService {

    /** Devise unique de la place de marché tant que la décision sur l'argent (TND, 3 décimales) n'est pas prise. */
    public static final String CURRENCY = "EUR";

    private final BookingRepository bookings;
    private final BookingMemberRepository members;
    private final BookingStateMachine bookingMachine;
    private final BookingMemberStateMachine memberMachine;
    private final BookingService bookingService;
    private final PayoutAccountService payouts;
    private final AgencyShareService agencyShares;

    public DirectBookingService(BookingRepository bookings, BookingMemberRepository members,
                                BookingStateMachine bookingMachine, BookingMemberStateMachine memberMachine,
                                BookingService bookingService, PayoutAccountService payouts,
                                AgencyShareService agencyShares) {
        this.bookings = bookings;
        this.members = members;
        this.bookingMachine = bookingMachine;
        this.memberMachine = memberMachine;
        this.bookingService = bookingService;
        this.payouts = payouts;
        this.agencyShares = agencyShares;
    }

    /**
     * Idempotent par origine : une même candidature, commande ou offre ne donne jamais deux réservations.
     *
     * @throws BusinessRuleException {@code CREATOR_NOT_PAYABLE} si le créateur n'a pas fini l'inscription à Stripe
     */
    @Transactional
    public Booking create(UUID brandId, UUID creatorId, CreativeRole role, BigDecimal price, String title,
                          Integer deliveryDays, BookingSource source, UUID sourceId, UUID actorUserId) {
        var existing = bookings.findBySourceTypeAndSourceId(source, sourceId);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (!payouts.isPayable(creatorId)) {
            throw new BusinessRuleException("CREATOR_NOT_PAYABLE",
                    "This creator has not finished the payout onboarding and cannot be booked yet");
        }
        Booking booking = bookings.saveAndFlush(Booking.direct(brandId, price, bookingService.feeOf(price, Currencies.PLATFORM, brandId), title,
                deliveryDays, source, sourceId));
        bookingMachine.recordCreation(booking, actorUserId, "Direct booking created (" + source + ")");
        BookingMember member = members.saveAndFlush(new BookingMember(booking.getId(), creatorId, role, price, null));
        agencyShares.freezeFor(member); // propriétaire d'une agence : parts figées dès la réservation
        memberMachine.transition(member, MemberInviteStatus.ACCEPTED);
        members.flush();
        return booking;
    }
}
