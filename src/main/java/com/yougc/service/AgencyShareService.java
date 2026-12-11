package com.yougc.service;

import com.yougc.entity.Agency;
import com.yougc.entity.AgencyMember;
import com.yougc.entity.BookingMember;
import com.yougc.entity.BookingMemberPayoutShare;
import com.yougc.enums.AgencyMemberStatus;
import com.yougc.exception.BusinessRuleException;
import com.yougc.repository.AgencyMemberRepository;
import com.yougc.repository.AgencyRepository;
import com.yougc.repository.BookingMemberPayoutShareRepository;
import com.yougc.util.ShareAllocator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * Fige les parts d'une agence au moment où l'un de ses créateurs est réservé. Si le membre de réservation est le
 * propriétaire d'une agence qui partage réellement ses revenus, une ligne par membre payé est enregistrée ; à la
 * libération, c'est elle qui décide qui reçoit quoi, quoi qu'il soit arrivé à l'agence depuis.
 */
@Service
public class AgencyShareService {

    private final AgencyRepository agencies;
    private final AgencyMemberRepository agencyMembers;
    private final BookingMemberPayoutShareRepository frozenShares;
    private final PayoutAccountService payouts;

    public AgencyShareService(AgencyRepository agencies, AgencyMemberRepository agencyMembers,
                              BookingMemberPayoutShareRepository frozenShares, PayoutAccountService payouts) {
        this.agencies = agencies;
        this.agencyMembers = agencyMembers;
        this.frozenShares = frozenShares;
        this.payouts = payouts;
    }

    /**
     * À appeler dès qu'un {@link BookingMember} est créé. Sans effet si le créateur n'est pas propriétaire d'une agence,
     * ou si l'agence garde tout pour son propriétaire (un versement unique, comme un créateur seul).
     *
     * @throws BusinessRuleException {@code CREATOR_NOT_PAYABLE} si un membre qui doit être payé n'a pas fini l'inscription
     *                               à Stripe : mieux vaut refuser la réservation que bloquer le séquestre à la libération
     */
    @Transactional
    public void freezeFor(BookingMember bookingMember) {
        Agency agency = agencies.findByOwnerCreatorId(bookingMember.getCreatorId()).orElse(null);
        if (agency == null) {
            return;
        }
        List<AgencyMember> paid = agencyMembers
                .findByAgencyIdAndStatusInOrderByCreatedAtAsc(agency.getId(), Set.of(AgencyMemberStatus.ACTIVE)).stream()
                .filter(m -> m.getShareBps() > 0).toList();
        boolean shared = paid.stream().anyMatch(m -> !m.getCreatorId().equals(agency.getOwnerCreatorId()));
        if (!shared) {
            return;
        }
        int total = paid.stream().mapToInt(AgencyMember::getShareBps).sum();
        if (total != ShareAllocator.FULL_BPS) {
            throw new IllegalStateException("Agency " + agency.getId() + " shares add up to " + total + " bps, not 10000");
        }
        for (AgencyMember member : paid) {
            if (!payouts.isPayable(member.getCreatorId())) {
                throw new BusinessRuleException("CREATOR_NOT_PAYABLE",
                        "A member of this agency has not finished the payout onboarding and cannot be booked yet");
            }
        }
        frozenShares.saveAll(paid.stream()
                .map(m -> new BookingMemberPayoutShare(bookingMember.getId(), m.getCreatorId(), m.getShareBps())).toList());
    }
}
