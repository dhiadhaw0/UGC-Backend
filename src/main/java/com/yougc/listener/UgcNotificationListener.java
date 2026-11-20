package com.yougc.listener;

import com.yougc.enums.NotificationType;
import com.yougc.event.UgcEvents.CampaignActivatedEvent;
import com.yougc.event.UgcEvents.CampaignCancelledEvent;
import com.yougc.event.UgcEvents.CampaignEscrowReleasedEvent;
import com.yougc.event.UgcEvents.CampaignOfferSentEvent;
import com.yougc.event.UgcEvents.CampaignCreatorRemovedEvent;
import com.yougc.event.UgcEvents.CampaignDisputeOpenedEvent;
import com.yougc.event.UgcEvents.CampaignDisputeResolvedEvent;
import com.yougc.event.UgcEvents.CampaignPaymentRefundedEvent;
import com.yougc.event.UgcEvents.DeadlineReminderDueEvent;
import com.yougc.event.UgcEvents.OfferRespondedEvent;
import com.yougc.event.UgcEvents.ProductShippedEvent;
import com.yougc.event.UgcEvents.UgcDeliverableApprovedEvent;
import com.yougc.event.UgcEvents.UgcDeliverableSubmittedEvent;
import com.yougc.event.UgcEvents.UgcRevisionRequestedEvent;
import com.yougc.service.CreatorProfileService;
import com.yougc.service.NotificationService;
import com.yougc.service.UgcCampaignService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Notifications des campagnes UGC (in-app, e-mail et push selon les préférences de chaque utilisateur). */
@Component
public class UgcNotificationListener {

    private final NotificationService notifications;
    private final UgcCampaignService campaigns;
    private final CreatorProfileService creatorProfiles;

    public UgcNotificationListener(NotificationService notifications, UgcCampaignService campaigns, CreatorProfileService creatorProfiles) {
        this.notifications = notifications;
        this.campaigns = campaigns;
        this.creatorProfiles = creatorProfiles;
    }

    @EventListener
    public void onOfferSent(CampaignOfferSentEvent e) {
        notifyCreator(e.creatorId(), NotificationType.UGC_OFFER, nameOf(e.campaignId()), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onOfferResponded(OfferRespondedEvent e) {
        notifications.notify(campaigns.brandUserIdOf(e.campaignId()),
                e.accepted() ? NotificationType.UGC_OFFER_ACCEPTED : NotificationType.UGC_OFFER_DECLINED,
                nameOf(e.campaignId()) + (e.expired() ? " (offre expirée)" : ""), data(e.campaignId(), e.campaignCreatorId()));
    }

    @EventListener
    public void onActivated(CampaignActivatedEvent e) {
        campaigns.creatorUserIds(e.campaignId(), java.util.EnumSet.of(com.yougc.enums.CreatorCampaignStatus.ACCEPTED))
                .forEach(u -> notifications.notify(u, NotificationType.UGC_CAMPAIGN_ACTIVE, nameOf(e.campaignId()), Map.of("campaignId", e.campaignId().toString())));
    }

    @EventListener
    public void onCancelled(CampaignCancelledEvent e) {
        campaigns.creatorUserIds(e.campaignId(), UgcCampaignService.ROSTER).stream().filter(u -> !u.equals(e.cancelledBy()))
                .forEach(u -> notifications.notify(u, NotificationType.UGC_CAMPAIGN_CANCELLED, nameOf(e.campaignId()),
                        Map.of("campaignId", e.campaignId().toString())));
    }

    @EventListener
    public void onShipped(ProductShippedEvent e) {
        notifyCreator(e.creatorId(), NotificationType.UGC_PRODUCT_SHIPPED, nameOf(e.campaignId()), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onSubmitted(UgcDeliverableSubmittedEvent e) {
        if (!"RAW".equals(e.type())) {
            notifications.notify(campaigns.brandUserIdOf(e.campaignId()), NotificationType.UGC_DELIVERABLE_SUBMITTED,
                    e.type() + " — " + nameOf(e.campaignId()), data(e.campaignId(), e.campaignCreatorId()));
        }
    }

    @EventListener
    public void onApproved(UgcDeliverableApprovedEvent e) {
        notifyCreator(e.creatorId(), NotificationType.UGC_DELIVERABLE_APPROVED,
                e.type() + (e.automatic() ? " (approbation automatique)" : ""), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onRevision(UgcRevisionRequestedEvent e) {
        notifyCreator(e.creatorId(), NotificationType.UGC_REVISION_REQUESTED, nameOf(e.campaignId()), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onReleased(CampaignEscrowReleasedEvent e) {
        notifyCreator(e.creatorId(), NotificationType.PAYMENT_RELEASED, nameOf(e.campaignId()), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onRefunded(CampaignPaymentRefundedEvent e) {
        notifications.notify(campaigns.brandUserIdOf(e.campaignId()), NotificationType.PAYMENT_REFUNDED,
                e.amount().toPlainString() + " €", Map.of("campaignId", e.campaignId().toString()));
    }

    @EventListener
    public void onDisputeOpened(CampaignDisputeOpenedEvent e) {
        UUID creatorUser = creatorProfiles.userIdOfCreator(e.creatorId());
        UUID other = e.openedBy().equals(creatorUser) ? campaigns.brandUserIdOf(e.campaignId()) : creatorUser;
        notifications.notify(other, NotificationType.DISPUTE_OPENED, nameOf(e.campaignId()), data(e.campaignId(), e.campaignCreatorId()));
    }

    @EventListener
    public void onDisputeResolved(CampaignDisputeResolvedEvent e) {
        for (UUID user : List.of(campaigns.brandUserIdOf(e.campaignId()), creatorProfiles.userIdOfCreator(e.creatorId()))) {
            notifications.notify(user, NotificationType.DISPUTE_RESOLVED, e.decision().name(), data(e.campaignId(), e.campaignCreatorId()));
        }
    }

    @EventListener
    public void onCreatorRemoved(CampaignCreatorRemovedEvent e) {
        notifyCreator(e.creatorId(), NotificationType.UGC_CREATOR_REMOVED, e.reason() == null ? "" : e.reason(), e.campaignId(), e.campaignCreatorId());
    }

    @EventListener
    public void onDeadlineReminder(DeadlineReminderDueEvent e) {
        notifications.notify(creatorProfiles.userIdOfCreator(e.creatorId()), NotificationType.DEADLINE_REMINDER, e.hoursBefore() + " h",
                Map.of("campaignId", e.campaignId().toString(), "campaignCreatorId", e.campaignCreatorId().toString(),
                        "hoursBefore", e.hoursBefore()));
    }

    private void notifyCreator(UUID creatorId, NotificationType type, String detail, UUID campaignId, UUID campaignCreatorId) {
        notifications.notify(creatorProfiles.userIdOfCreator(creatorId), type, detail, data(campaignId, campaignCreatorId));
    }

    private String nameOf(UUID campaignId) {
        return campaigns.campaignById(campaignId).getName();
    }

    private static Map<String, Object> data(UUID campaignId, UUID campaignCreatorId) {
        return Map.of("campaignId", campaignId.toString(), "campaignCreatorId", campaignCreatorId.toString());
    }
}
