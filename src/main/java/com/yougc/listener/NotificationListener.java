package com.yougc.listener;

import com.yougc.enums.NotificationType;
import com.yougc.enums.VerificationStatus;
import com.yougc.event.BookingEvents.BookingCancelledEvent;
import com.yougc.event.BookingEvents.BookingConfirmedEvent;
import com.yougc.event.BookingEvents.BookingCreatedEvent;
import com.yougc.event.BookingEvents.CreatorDeclinedEvent;
import com.yougc.event.BookingEvents.MembersAcceptedEvent;
import com.yougc.event.ChatMessageSentEvent;
import com.yougc.event.CreatorVerificationDecidedEvent;
import com.yougc.event.DeliveryEvents.DeliveryApprovedEvent;
import com.yougc.event.DeliveryEvents.DeliverySubmittedEvent;
import com.yougc.event.DeliveryEvents.DisputeOpenedEvent;
import com.yougc.event.DeliveryEvents.DisputeResolvedEvent;
import com.yougc.event.DeliveryEvents.ReviewPostedEvent;
import com.yougc.event.DeliveryEvents.RevisionRequestedEvent;
import com.yougc.event.PaymentEvents.EscrowReleasedEvent;
import com.yougc.event.PaymentEvents.PaymentRefundedEvent;
import com.yougc.service.BookingService;
import com.yougc.service.BookingService.Participants;
import com.yougc.service.ChatService;
import com.yougc.service.CreatorProfileService;
import com.yougc.service.NotificationService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Transforme les événements métier en notifications (in-app dans la transaction ; e-mail et push après commit).
 * Les préférences de chaque utilisateur sont appliquées par {@link NotificationService}.
 */
@Component
public class NotificationListener {

    private final NotificationService notifications;
    private final BookingService bookings;
    private final ChatService chat;
    private final CreatorProfileService creators;

    public NotificationListener(NotificationService notifications, BookingService bookings, ChatService chat,
                                CreatorProfileService creators) {
        this.notifications = notifications;
        this.bookings = bookings;
        this.chat = chat;
        this.creators = creators;
    }

    @EventListener
    public void onBookingCreated(BookingCreatedEvent e) {
        bookings.invitedUserIds(e.bookingId())
                .forEach(u -> notifications.notify(u, NotificationType.BOOKING_INVITATION, "", booking(e.bookingId())));
    }

    @EventListener
    public void onMembersAccepted(MembersAcceptedEvent e) {
        notifications.notify(bookings.participantsOf(e.bookingId()).brandUserId(), NotificationType.ALL_MEMBERS_ACCEPTED, "",
                booking(e.bookingId()));
    }

    @EventListener
    public void onCreatorDeclined(CreatorDeclinedEvent e) {
        notifications.notify(bookings.participantsOf(e.bookingId()).brandUserId(), NotificationType.MEMBER_DECLINED,
                e.expired() ? "(invitation expirée)" : "", booking(e.bookingId()));
        if (e.replacementMemberId() != null) {
            UUID replacement = bookings.userIdOfMember(e.replacementMemberId());
            if (replacement != null) {
                notifications.notify(replacement, NotificationType.BOOKING_INVITATION, "", booking(e.bookingId()));
            }
        }
    }

    @EventListener
    public void onBookingConfirmed(BookingConfirmedEvent e) {
        everyone(e.bookingId(), null).forEach(u -> notifications.notify(u, NotificationType.BOOKING_CONFIRMED, "", booking(e.bookingId())));
    }

    @EventListener
    public void onBookingCancelled(BookingCancelledEvent e) {
        List<UUID> recipients = new ArrayList<>(everyone(e.bookingId(), e.cancelledBy()));
        bookings.invitedUserIds(e.bookingId()).stream().filter(u -> !u.equals(e.cancelledBy())).forEach(recipients::add);
        recipients.forEach(u -> notifications.notify(u, NotificationType.BOOKING_CANCELLED, e.reason() == null ? "" : e.reason(),
                booking(e.bookingId())));
    }

    @EventListener
    public void onChatMessage(ChatMessageSentEvent e) {
        if (e.senderId() == null) {
            return; // message système
        }
        UUID bookingId = chat.bookingOfConversation(e.conversationId());
        UUID campaignId = chat.campaignOfConversation(e.conversationId());
        UUID quoteId = chat.quoteOfConversation(e.conversationId());
        String preview = chat.preview(e.messageId());
        chat.otherParticipants(e.conversationId(), e.senderId()).forEach(u -> notifications.notify(u, NotificationType.NEW_MESSAGE,
                preview, Map.of("conversationId", e.conversationId().toString(), "bookingId", bookingId == null ? "" : bookingId.toString(),
                        "campaignId", campaignId == null ? "" : campaignId.toString(),
                        "quoteId", quoteId == null ? "" : quoteId.toString())));
    }

    @EventListener
    public void onDeliverySubmitted(DeliverySubmittedEvent e) {
        notifications.notify(bookings.participantsOf(e.bookingId()).brandUserId(), NotificationType.DELIVERABLE_TO_REVIEW, "",
                delivery(e.bookingId(), e.deliveryId()));
    }

    @EventListener
    public void onDeliveryApproved(DeliveryApprovedEvent e) {
        notifications.notify(creators.userIdOfCreator(e.creatorId()), NotificationType.DELIVERABLE_APPROVED,
                e.automatic() ? "(approbation automatique)" : "", delivery(e.bookingId(), e.deliveryId()));
    }

    @EventListener
    public void onRevisionRequested(RevisionRequestedEvent e) {
        notifications.notify(creators.userIdOfCreator(e.creatorId()), NotificationType.REVISION_REQUESTED, "",
                delivery(e.bookingId(), e.deliveryId()));
    }

    @EventListener
    public void onEscrowReleased(EscrowReleasedEvent e) {
        notifications.notify(creators.userIdOfCreator(e.creatorId()), NotificationType.PAYMENT_RELEASED, "", booking(e.bookingId()));
    }

    @EventListener
    public void onPaymentRefunded(PaymentRefundedEvent e) {
        notifications.notify(bookings.participantsOf(e.bookingId()).brandUserId(), NotificationType.PAYMENT_REFUNDED,
                e.amount().toPlainString() + " €", booking(e.bookingId()));
    }

    @EventListener
    public void onDisputeOpened(DisputeOpenedEvent e) {
        everyone(e.bookingId(), e.openedBy()).forEach(u -> notifications.notify(u, NotificationType.DISPUTE_OPENED, "",
                Map.of("bookingId", e.bookingId().toString(), "disputeId", e.disputeId().toString())));
    }

    @EventListener
    public void onDisputeResolved(DisputeResolvedEvent e) {
        everyone(e.bookingId(), null).forEach(u -> notifications.notify(u, NotificationType.DISPUTE_RESOLVED, e.decision().name(),
                Map.of("bookingId", e.bookingId().toString(), "disputeId", e.disputeId().toString())));
    }

    @EventListener
    public void onReviewPosted(ReviewPostedEvent e) {
        notifications.notify(e.revieweeUserId(), NotificationType.REVIEW_RECEIVED, e.rating() + "/5", booking(e.bookingId()));
    }

    @EventListener
    public void onCreatorVerificationDecided(CreatorVerificationDecidedEvent e) {
        if (e.to() == VerificationStatus.VERIFIED) {
            notifications.notify(e.userId(), NotificationType.CREATOR_VERIFIED, "", Map.of());
        } else if (e.to() == VerificationStatus.REJECTED) {
            notifications.notify(e.userId(), NotificationType.CREATOR_REJECTED, e.reason() == null ? "" : e.reason(), Map.of());
        }
    }

    /** La marque et les créateurs ayant accepté, sauf {@code except}. */
    private List<UUID> everyone(UUID bookingId, UUID except) {
        Participants p = bookings.participantsOf(bookingId);
        List<UUID> all = new ArrayList<>();
        all.add(p.brandUserId());
        all.addAll(p.creatorUserIds());
        return all.stream().filter(Objects::nonNull).filter(u -> !u.equals(except)).distinct().toList();
    }

    private static Map<String, Object> booking(UUID bookingId) {
        return Map.of("bookingId", bookingId.toString());
    }

    private static Map<String, Object> delivery(UUID bookingId, UUID deliveryId) {
        return Map.of("bookingId", bookingId.toString(), "deliveryId", deliveryId.toString());
    }
}
