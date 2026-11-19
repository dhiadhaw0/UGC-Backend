package com.yougc.service;

import com.yougc.entity.BookingMember;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

/** Seule classe autorisée à changer le statut d'invitation d'un membre : INVITED → ACCEPTED / DECLINED / EXPIRED. */
@Component
public class BookingMemberStateMachine {

    private static final Map<MemberInviteStatus, Set<MemberInviteStatus>> ALLOWED = Map.of(
            MemberInviteStatus.INVITED, Set.of(MemberInviteStatus.ACCEPTED, MemberInviteStatus.DECLINED, MemberInviteStatus.EXPIRED),
            MemberInviteStatus.ACCEPTED, Set.of(),
            MemberInviteStatus.DECLINED, Set.of(),
            MemberInviteStatus.EXPIRED, Set.of());

    private final Clock clock;

    public BookingMemberStateMachine(Clock clock) {
        this.clock = clock;
    }

    public boolean canTransition(MemberInviteStatus from, MemberInviteStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public MemberInviteStatus transition(BookingMember member, MemberInviteStatus to) {
        MemberInviteStatus from = member.getInviteStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("BookingMember", from, to);
        }
        member.applyInviteStatus(to, clock.instant());
        return from;
    }
}
