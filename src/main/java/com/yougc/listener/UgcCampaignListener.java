package com.yougc.listener;

import com.yougc.event.UgcEvents.CampaignActivatedEvent;
import com.yougc.event.UgcEvents.CampaignFundedEvent;
import com.yougc.event.UgcEvents.InsightRecordedEvent;
import com.yougc.event.UgcEvents.OfferRespondedEvent;
import com.yougc.event.UgcEvents.UgcDeliverableApprovedEvent;
import com.yougc.service.ShippingService;
import com.yougc.service.UgcCampaignService;
import com.yougc.service.UgcScoreService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Chaîne d'événements d'une campagne UGC : CampaignFunded → campagne ACTIVE → envois créés ; les réponses aux offres
 * et les contenus FINAL approuvés recalculent les scores du créateur. Listeners synchrones : même transaction.
 */
@Component
public class UgcCampaignListener {

    private final UgcCampaignService campaigns;
    private final ShippingService shipping;
    private final UgcScoreService scores;

    public UgcCampaignListener(UgcCampaignService campaigns, ShippingService shipping, UgcScoreService scores,
                               com.yougc.service.ChatService chat) {
        this.chat = chat;
        this.campaigns = campaigns;
        this.shipping = shipping;
        this.scores = scores;
    }

    private final com.yougc.service.ChatService chat;

    @EventListener
    public void onFunded(CampaignFundedEvent event) {
        campaigns.activate(event.campaignId());
    }

    @EventListener
    public void onActivated(CampaignActivatedEvent event) {
        shipping.createForCampaign(event.campaignId());
        chat.openCampaignConversation(event.campaignId(), campaigns.brandUserIdOf(event.campaignId()),
                campaigns.creatorUserIds(event.campaignId(), java.util.EnumSet.of(com.yougc.enums.CreatorCampaignStatus.ACCEPTED)));
    }

    @EventListener
    public void onCreatorRemoved(com.yougc.event.UgcEvents.CampaignCreatorRemovedEvent event) {
        chat.leaveCampaignConversation(event.campaignId(), campaigns.userIdOfCreator(event.creatorId()));
    }

    @EventListener
    public void onOfferResponded(OfferRespondedEvent event) {
        if (!event.accepted()) {
            scores.recompute(event.creatorId());
        }
    }

    @EventListener
    public void onInsightRecorded(InsightRecordedEvent event) {
        scores.recompute(event.creatorId());
    }

    @EventListener
    public void onDeliverableApproved(UgcDeliverableApprovedEvent event) {
        if ("FINAL".equals(event.type())) {
            scores.recompute(event.creatorId());
        }
    }
}
