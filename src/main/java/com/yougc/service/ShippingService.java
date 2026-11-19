package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.UgcDtos.ShippingUpdate;
import com.yougc.dto.UgcDtos.ShippingView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcShipping;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.ShippingStatus;
import com.yougc.event.UgcEvents.ProductReceivedEvent;
import com.yougc.event.UgcEvents.ProductShippedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.UgcShippingRepository;
import com.yougc.util.AesGcmCipher;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Logistique (M14) : le créateur donne son adresse (chiffrée AES-256-GCM en base), la marque expédie et renseigne le
 * suivi, le créateur confirme la réception — ce qui fait courir son délai de livraison.
 */
@Service
public class ShippingService {

    private static final Set<CampaignStatus> OPEN_CAMPAIGN = EnumSet.of(CampaignStatus.ACTIVE, CampaignStatus.REVIEWING);

    private final UgcShippingRepository shippings;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcCampaignService campaigns;
    private final ShippingStateMachine machine;
    private final AesGcmCipher cipher;
    private final PlatformSettingsService settings;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ShippingService(UgcShippingRepository shippings, CampaignCreatorRepository campaignCreators, UgcCampaignService campaigns,
                           ShippingStateMachine machine, AesGcmCipher cipher, PlatformSettingsService settings,
                           ApplicationEventPublisher events, Clock clock) {
        this.shippings = shippings;
        this.campaignCreators = campaignCreators;
        this.campaigns = campaigns;
        this.machine = machine;
        this.cipher = cipher;
        this.settings = settings;
        this.events = events;
        this.clock = clock;
    }

    /** CampaignActivated : un envoi (TO_SHIP) par créateur ayant accepté, si la campagne expédie un produit. */
    @Transactional
    public void createForCampaign(UUID campaignId) {
        UgcCampaign campaign = campaigns.campaignById(campaignId);
        if (!campaign.isShipsProduct()) {
            return;
        }
        for (CampaignCreator cc : campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.ACCEPTED))) {
            if (shippings.findByCampaignCreatorId(cc.getId()).isEmpty()) {
                shippings.save(new UgcShipping(cc.getId()));
            }
        }
    }

    @Transactional(readOnly = true)
    public ShippingView get(Actor actor, UUID campaignCreatorId) {
        campaigns.participation(actor, campaignCreatorId, false); // contrôle d'accès
        UgcShipping s = shippings.findByCampaignCreatorId(campaignCreatorId)
                .orElseThrow(() -> new ResourceNotFoundException("shipping of campaign creator", campaignCreatorId));
        return view(s, actor);
    }

    // ------------------------------------------------------------------ PUT /shipping

    @Transactional
    public ShippingView update(Actor actor, UUID campaignCreatorId, ShippingUpdate request) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the creator (address) and the brand (shipment) update a shipping");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, true);
        requireShippable(p.campaign(), p.creator());
        UgcShipping s = shippings.findByCampaignCreatorIdForUpdate(campaignCreatorId)
                .orElseThrow(() -> new ResourceNotFoundException("shipping of campaign creator", campaignCreatorId));
        if (actor.isCreator()) {
            updateAddress(s, request);
        } else {
            updateShipment(p, s, request);
        }
        shippings.flush();
        return view(s, actor);
    }

    private void updateAddress(UgcShipping s, ShippingUpdate request) {
        if (request.address() == null || request.address().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "address is required");
        }
        if (s.getStatus() == ShippingStatus.RECEIVED) {
            throw new ConflictException("SHIPPING_CLOSED", "The product was already received");
        }
        s.changeEncryptedAddress(cipher.encrypt(request.address().trim()));
    }

    private void updateShipment(UgcCampaignService.Participation p, UgcShipping s, ShippingUpdate request) {
        ShippingStatus target = request.status() == null ? ShippingStatus.SHIPPED : request.status();
        if (target != ShippingStatus.SHIPPED && target != ShippingStatus.DELIVERED && target != ShippingStatus.LOST) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "status can only be SHIPPED, DELIVERED or LOST (RECEIVED is confirmed by the creator)");
        }
        if (s.getEncryptedAddress() == null) {
            throw new ConflictException("ADDRESS_MISSING", "The creator has not given a shipping address yet");
        }
        Instant now = clock.instant();
        if (target == ShippingStatus.SHIPPED) {
            if (blank(request.carrier()) || blank(request.trackingNumber())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "carrier and trackingNumber are required to ship");
            }
            boolean firstShipment = s.getStatus() != ShippingStatus.SHIPPED;
            if (firstShipment) {
                machine.transition(s, ShippingStatus.SHIPPED);
            } else if (s.getStatus() == ShippingStatus.RECEIVED) {
                throw new ConflictException("SHIPPING_CLOSED", "The product was already received");
            }
            s.ship(request.carrier().trim(), request.trackingNumber().trim(), firstShipment ? now : s.getShippedAt());
            if (firstShipment) {
                events.publishEvent(new ProductShippedEvent(p.campaign().getId(), p.creator().getId(), p.creator().getCreatorId()));
            }
        } else {
            machine.transition(s, target);
        }
    }

    // ------------------------------------------------------------------ POST /shipping/received

    @Transactional
    public ShippingView confirmReception(Actor actor, UUID campaignCreatorId) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the creator confirms the reception");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, true);
        requireShippable(p.campaign(), p.creator());
        UgcShipping s = shippings.findByCampaignCreatorIdForUpdate(campaignCreatorId)
                .orElseThrow(() -> new ResourceNotFoundException("shipping of campaign creator", campaignCreatorId));
        Instant now = clock.instant();
        machine.transition(s, ShippingStatus.RECEIVED);
        s.markReceived(now);
        // Le délai de livraison court à partir de la réception du produit.
        p.creator().scheduleDeadline(now.plus(settings.getDays(PlatformSettingsService.Keys.UGC_DELIVERY_DAYS)));
        shippings.flush();
        events.publishEvent(new ProductReceivedEvent(p.campaign().getId(), p.creator().getId(), p.creator().getCreatorId()));
        return view(s, actor);
    }

    // ------------------------------------------------------------------ règles communes

    private void requireShippable(UgcCampaign campaign, CampaignCreator cc) {
        if (!campaign.isShipsProduct()) {
            throw new ConflictException("NO_SHIPPING_REQUIRED", "This campaign does not ship a product");
        }
        if (!OPEN_CAMPAIGN.contains(campaign.getStatus()) || cc.getStatus() != CreatorCampaignStatus.ACCEPTED) {
            throw new ConflictException("SHIPPING_NOT_AVAILABLE", "Shipping is only handled for accepted creators of an active campaign");
        }
    }

    /** L'adresse déchiffrée n'est montrée qu'au créateur concerné et à la marque de la campagne. */
    private ShippingView view(UgcShipping s, Actor actor) {
        String address = actor.isAdmin() || s.getEncryptedAddress() == null ? null : cipher.decrypt(s.getEncryptedAddress());
        return new ShippingView(s.getCampaignCreatorId(), s.getStatus(), address, s.getCarrier(), s.getTrackingNumber(),
                s.getShippedAt(), s.getReceivedAt());
    }

    private static boolean blank(String v) {
        return v == null || v.isBlank();
    }
}
