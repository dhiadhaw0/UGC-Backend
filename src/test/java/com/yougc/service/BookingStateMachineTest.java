package com.yougc.service;

import com.yougc.entity.Booking;
import com.yougc.entity.BookingMember;
import com.yougc.entity.BookingStatusHistory;
import com.yougc.enums.BookingMode;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.repository.BookingStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingStateMachineTest {

    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");

    private BookingStatusHistoryRepository historyRepo;
    private BookingStateMachine machine;

    /** Toutes les transitions autorisées par la spec (section 6). */
    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED = Map.of(
            BookingStatus.PENDING, EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED, EnumSet.of(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
            BookingStatus.IN_PROGRESS, EnumSet.of(BookingStatus.DELIVERED, BookingStatus.DISPUTED),
            BookingStatus.DELIVERED, EnumSet.of(BookingStatus.COMPLETED, BookingStatus.DISPUTED),
            BookingStatus.COMPLETED, EnumSet.noneOf(BookingStatus.class),
            BookingStatus.CANCELLED, EnumSet.noneOf(BookingStatus.class),
            BookingStatus.DISPUTED, EnumSet.of(BookingStatus.COMPLETED, BookingStatus.CANCELLED));

    @BeforeEach
    void setUp() {
        historyRepo = Mockito.mock(BookingStatusHistoryRepository.class);
        machine = new BookingStateMachine(historyRepo, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Booking bookingIn(BookingStatus status) {
        Booking b = new Booking(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, BookingMode.SUGGEST,
                BigDecimal.TEN, BigDecimal.ONE, LocalDate.now(), "Paris");
        b.applyStatus(status);
        return b;
    }

    @ParameterizedTest
    @EnumSource(BookingStatus.class)
    void everyAllowedTransitionWorksAndEveryOtherOneIsRejected(BookingStatus from) {
        for (BookingStatus to : BookingStatus.values()) {
            Booking booking = bookingIn(from);
            if (ALLOWED.get(from).contains(to)) {
                assertThat(machine.transition(booking, to, UUID.randomUUID(), "r")).isEqualTo(from);
                assertThat(booking.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(booking, to, null, "r"))
                        .as(from + " -> " + to)
                        .isInstanceOf(IllegalStateTransitionException.class);
                assertThat(booking.getStatus()).isEqualTo(from); // inchangé
            }
        }
    }

    @Test
    void canTransitionMatchesTheSpecTable() {
        for (BookingStatus from : BookingStatus.values()) {
            for (BookingStatus to : BookingStatus.values()) {
                assertThat(machine.canTransition(from, to)).as(from + " -> " + to).isEqualTo(ALLOWED.get(from).contains(to));
            }
        }
    }

    @Test
    void theMainPathIsPendingConfirmedInProgressDeliveredCompleted() {
        Booking booking = bookingIn(BookingStatus.PENDING);

        for (BookingStatus next : new BookingStatus[]{BookingStatus.CONFIRMED, BookingStatus.IN_PROGRESS,
                BookingStatus.DELIVERED, BookingStatus.COMPLETED}) {
            machine.transition(booking, next, null, null);
        }

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.COMPLETED);
    }

    @Test
    void everySuccessfulTransitionWritesAHistoryRow() {
        Booking booking = bookingIn(BookingStatus.PENDING);
        UUID user = UUID.randomUUID();

        machine.transition(booking, BookingStatus.CONFIRMED, user, "Members accepted");

        ArgumentCaptor<BookingStatusHistory> captor = ArgumentCaptor.forClass(BookingStatusHistory.class);
        Mockito.verify(historyRepo).save(captor.capture());
        BookingStatusHistory row = captor.getValue();
        assertThat(row.getFromStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(row.getToStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(row.getChangedBy()).isEqualTo(user);
        assertThat(row.getReason()).isEqualTo("Members accepted");
        assertThat(row.getChangedAt()).isEqualTo(NOW);
    }

    @Test
    void aRejectedTransitionWritesNoHistory() {
        Booking booking = bookingIn(BookingStatus.COMPLETED);

        assertThatThrownBy(() -> machine.transition(booking, BookingStatus.PENDING, null, null))
                .isInstanceOf(IllegalStateTransitionException.class);

        Mockito.verifyNoInteractions(historyRepo);
    }

    @Test
    void creationIsRecordedWithoutAPreviousStatus() {
        Booking booking = bookingIn(BookingStatus.PENDING);

        machine.recordCreation(booking, null, "Booking created");

        ArgumentCaptor<BookingStatusHistory> captor = ArgumentCaptor.forClass(BookingStatusHistory.class);
        Mockito.verify(historyRepo).save(captor.capture());
        assertThat(captor.getValue().getFromStatus()).isNull();
        assertThat(captor.getValue().getToStatus()).isEqualTo(BookingStatus.PENDING);
    }

    // ---- statut d'invitation d'un membre ----

    @ParameterizedTest
    @EnumSource(MemberInviteStatus.class)
    void memberInvitationsMoveOnlyFromInvited(MemberInviteStatus from) {
        BookingMemberStateMachine memberMachine = new BookingMemberStateMachine(Clock.fixed(NOW, ZoneOffset.UTC));
        for (MemberInviteStatus to : MemberInviteStatus.values()) {
            BookingMember member = new BookingMember(UUID.randomUUID(), UUID.randomUUID(), CreativeRole.MODEL, BigDecimal.TEN, NOW);
            member.applyInviteStatus(from, NOW);
            boolean allowed = from == MemberInviteStatus.INVITED && to != MemberInviteStatus.INVITED;
            if (allowed) {
                memberMachine.transition(member, to);
                assertThat(member.getInviteStatus()).isEqualTo(to);
                assertThat(member.getRespondedAt()).isEqualTo(NOW);
            } else {
                assertThatThrownBy(() -> memberMachine.transition(member, to)).as(from + " -> " + to)
                        .isInstanceOf(IllegalStateTransitionException.class);
            }
        }
    }

    @Test
    void anInvitationExpiresOnlyWhileInvitedAndPastItsDeadline() {
        BookingMember member = new BookingMember(UUID.randomUUID(), UUID.randomUUID(), CreativeRole.MODEL, BigDecimal.TEN,
                NOW.plusSeconds(60));

        assertThat(member.isExpiredAt(NOW)).isFalse();
        assertThat(member.isExpiredAt(NOW.plusSeconds(60))).isTrue(); // l'échéance est incluse
        member.applyInviteStatus(MemberInviteStatus.ACCEPTED, NOW);
        assertThat(member.isExpiredAt(NOW.plusSeconds(600))).isFalse();
    }
}
