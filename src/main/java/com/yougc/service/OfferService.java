package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.UgcDtos.OfferView;
import com.yougc.dto.UgcDtos.OffersRequest;
import com.yougc.dto.UgcDtos.OffersView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcBrief;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.ShippingStatus;
import com.yougc.event.UgcEvents.CampaignOfferSentEvent;
import com.yougc.event.UgcEvents.OfferRespondedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.UgcBriefRepository;
import com.yougc.repository.UgcShippingRepository;
import com.yougc.util.PageRequests;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Offres en masse (M12) : la marque met les offres en file, une tâche les envoie à la cadence
 * {@code bulk_offers_per_minute} (50 par minute par défaut). Le créateur accepte ou refuse ; un refus ou une
 * expiration déclenche le remplacement automatique.
 */
@Service
public class OfferService {

    private static final Logger log = LoggerFactory.getLogger(OfferService.class);
    private static final Set<String> SORTABLE = Set.of("createdAt", "price", "status");

    private final CampaignCreatorRepository campaignCreators;
    private final UgcBriefRepository briefs;
    private final UgcShippingRepository shippings;
    private final BrandRepository brandRepository;
    private final UgcCampaignService campaigns;
    private final ReplacementService replacements;
    private final CampaignCreatorStateMachine machine;
    private final CreatorProfileService creatorProfiles;
    private final PlatformSettingsService settings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OfferService(CampaignCreatorRepository campaignCreators, UgcBriefRepository briefs, UgcShippingRepository shippings,
                        BrandRepository brandRepository, UgcCampaignService campaigns, ReplacementService replacements,
                        CampaignCreatorStateMachine machine, CreatorProfileService creatorProfiles,
                        PlatformSettingsService settings, ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
        this.campaignCreators = campaignCreators;
        this.briefs = briefs;
        this.shippings = shippings;
        this.brandRepository = brandRepository;
        this.campaigns = campaigns;
        this.replacements = replacements;
        this.machine = machine;
        this.creatorProfiles = creatorProfiles;
        this.settings = settings;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ POST /offers : mise en file

    /** Met en file les offres pas encore envoyées (toutes, ou celles de la liste). Rien n'est envoyé ici. */
    @Transactional
    public OffersView queue(Actor actor, UUID campaignId, OffersRequest request) {
        UgcCampaign campaign = campaigns.lockedBrandCampaign(actor, campaignId);
        if (campaign.getStatus() != CampaignStatus.MATCHING) {
            throw new ConflictException("CAMPAIGN_NOT_MATCHING", "Offers can only be sent while the campaign is in MATCHING (it is "
                    + campaign.getStatus() + ")");
        }
        if (briefs.findByCampaignId(campaignId).isEmpty()) {
            throw new ConflictException("BRIEF_REQUIRED", "Write or generate the campaign brief before sending offers");
        }
        Set<UUID> only = request == null || request.campaignCreatorIds() == null || request.campaignCreatorIds().isEmpty()
                ? null : new HashSet<>(request.campaignCreatorIds());
        List<CampaignCreator> candidates = campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.PENDING));
        if (only != null) {
            Set<UUID> known = new HashSet<>();
            candidates.forEach(c -> known.add(c.getId()));
            if (!known.containsAll(only)) {
                throw new ResourceNotFoundException("campaign creator", only.stream().filter(id -> !known.contains(id)).findFirst().orElseThrow());
            }
        }
        Instant now = clock.instant();
        int queued = 0;
        int skipped = 0;
        for (CampaignCreator c : candidates) {
            if (only != null && !only.contains(c.getId())) {
                continue;
            }
            if (c.getOfferedAt() != null || c.getOfferQueuedAt() != null) {
                skipped++;
            } else {
                c.queueOffer(now);
                queued++;
            }
        }
        campaignCreators.flush();
        return new OffersView(queued, skipped);
    }

    // ------------------------------------------------------------------ tâche d'envoi (cadence)

    /**
     * Envoie les offres en file, sans dépasser {@code bulk_offers_per_minute} offres sur la dernière minute.
     * @return nombre d'offres envoyées
     */
    @Transactional
    public int dispatchQueued() {
        Instant now = clock.instant();
        int perMinute = settings.getInt(PlatformSettingsService.Keys.BULK_OFFERS_PER_MINUTE);
        long alreadySent = campaignCreators.countOffersSentSince(now.minus(Duration.ofMinutes(1)));
        int allowed = (int) Math.max(0, perMinute - alreadySent);
        if (allowed == 0) {
            return 0;
        }
        Duration expiry = settings.getHours(PlatformSettingsService.Keys.INVITE_EXPIRY_HOURS);
        int sent = 0;
        for (UUID id : campaignCreators.findQueuedOfferIds(PageRequest.of(0, allowed))) {
            CampaignCreator c = campaignCreators.findByIdForUpdate(id).orElse(null);
            if (c == null || c.getOfferedAt() != null || c.getStatus() != CreatorCampaignStatus.PENDING) {
                continue;
            }
            c.sendOffer(now, now.plus(expiry));
            sent++;
            events.publishEvent(new CampaignOfferSentEvent(c.getCampaignId(), c.getId(), c.getCreatorId()));
        }
        campaignCreators.flush();
        if (sent > 0) {
            log.info("Sent {} campaign offer(s)", sent);
        }
        return sent;
    }

    // ------------------------------------------------------------------ réponse du créateur

    @Transactional
    public OfferView accept(Actor actor, UUID campaignCreatorId) {
        return respond(actor, campaignCreatorId, true);
    }

    @Transactional
    public OfferView decline(Actor actor, UUID campaignCreatorId) {
        return respond(actor, campaignCreatorId, false);
    }

    private OfferView respond(Actor actor, UUID campaignCreatorId, boolean accept) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the invited creator answers an offer");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, true);
        CampaignCreator cc = p.creator();
        UgcCampaign campaign = p.campaign();
        if (cc.getStatus() != CreatorCampaignStatus.PENDING || !cc.isOfferSent()) {
            throw new ConflictException("OFFER_NOT_OPEN", "This offer cannot be answered (status " + cc.getStatus()
                    + (cc.isOfferSent() ? "" : ", not sent yet") + ")");
        }
        if (cc.isOfferExpiredAt(clock.instant())) {
            throw new ConflictException("OFFER_EXPIRED", "This offer has expired");
        }
        if (campaign.getStatus() != CampaignStatus.MATCHING) {
            throw new ConflictException("CAMPAIGN_NOT_MATCHING", "This campaign no longer takes answers (it is " + campaign.getStatus() + ")");
        }
        Instant now = clock.instant();
        cc.respond(now);
        if (accept) {
            machine.transition(cc, CreatorCampaignStatus.ACCEPTED);
            events.publishEvent(new OfferRespondedEvent(campaign.getId(), cc.getId(), cc.getCreatorId(), true, false, null));
        } else {
            declineAndReplace(campaign, cc, false);
        }
        campaignCreators.flush();
        return view(cc, campaign);
    }

    /** Refus ou expiration : DECLINED, puis remplaçant s'il y en a un (l'ancien passe alors en REPLACED). */
    private void declineAndReplace(UgcCampaign campaign, CampaignCreator cc, boolean expired) {
        machine.transition(cc, CreatorCampaignStatus.DECLINED);
        Optional<CampaignCreator> replacement = replacements.replace(campaign, cc);
        events.publishEvent(new OfferRespondedEvent(campaign.getId(), cc.getId(), cc.getCreatorId(), false, expired,
                replacement.map(CampaignCreator::getId).orElse(null)));
    }

    // ------------------------------------------------------------------ expiration

    /** Offres envoyées sans réponse après {@code invite_expiry_hours} : traitées comme un refus. @return nombre traité */
    public int expireOffers() {
        List<UUID> ids = tx.execute(s -> campaignCreators.findExpiredOfferIds(clock.instant()));
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                Boolean expired = tx.execute(s -> expireOne(id));
                done += Boolean.TRUE.equals(expired) ? 1 : 0;
            } catch (RuntimeException e) {
                log.error("Could not expire offer {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    private boolean expireOne(UUID id) {
        CampaignCreator probe = campaignCreators.findById(id).orElse(null);
        if (probe == null) {
            return false;
        }
        UgcCampaignService.Participation p = campaigns.participation(new Actor(null, com.yougc.enums.UserType.ADMIN), id, true);
        CampaignCreator cc = p.creator();
        if (cc.getStatus() != CreatorCampaignStatus.PENDING || !cc.isOfferExpiredAt(clock.instant())) {
            return false;
        }
        if (p.campaign().getStatus() != CampaignStatus.MATCHING) {
            return false;
        }
        cc.respond(clock.instant());
        declineAndReplace(p.campaign(), cc, true);
        return true;
    }

    // ------------------------------------------------------------------ GET /ugc/offers (côté créateur)

    @Transactional(readOnly = true)
    public PageResponse<OfferView> myOffers(Actor actor, CreatorCampaignStatus status, Pageable pageable) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only creators have campaign offers");
        }
        UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<CampaignCreator> page = status == null ? campaignCreators.findByCreatorId(creatorId, safe)
                : campaignCreators.findByCreatorIdAndStatus(creatorId, status, safe);
        // Un créateur ne voit que les offres déjà envoyées (jamais celles encore en file ou à l'état de shortlist).
        List<CampaignCreator> sent = page.getContent().stream().filter(CampaignCreator::isOfferSent).toList();
        // Campagnes, briefs, marques et envois chargés par lots (4 requêtes pour toute la page, pas 4 par offre).
        Map<UUID, UgcCampaign> byCampaign = campaigns.campaignsById(sent.stream().map(CampaignCreator::getCampaignId).collect(Collectors.toSet()));
        Map<UUID, UgcBrief> briefByCampaign = sent.isEmpty() ? Map.of() : briefs.findByCampaignIdIn(byCampaign.keySet()).stream()
                .collect(Collectors.toMap(UgcBrief::getCampaignId, b -> b));
        Map<UUID, String> brandNames = sent.isEmpty() ? Map.of() : brandRepository.findAllById(
                byCampaign.values().stream().map(UgcCampaign::getBrandId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(com.yougc.entity.Brand::getId, com.yougc.entity.Brand::getCompanyName));
        Map<UUID, ShippingStatus> shippingByCc = sent.isEmpty() ? Map.of() : shippings.findByCampaignCreatorIdIn(
                sent.stream().map(CampaignCreator::getId).toList()).stream()
                .collect(Collectors.toMap(com.yougc.entity.UgcShipping::getCampaignCreatorId, com.yougc.entity.UgcShipping::getStatus));
        List<OfferView> views = new ArrayList<>();
        for (CampaignCreator cc : sent) {
            UgcCampaign campaign = byCampaign.get(cc.getCampaignId());
            if (campaign != null) {
                views.add(view(cc, campaign, briefByCampaign.get(campaign.getId()), brandNames.getOrDefault(campaign.getBrandId(), ""),
                        shippingByCc.get(cc.getId())));
            }
        }
        return new PageResponse<>(views, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    /** Une offre du créateur connecté (id = créateur de campagne) ; 404 si ce n'est pas la sienne ou si elle n'est pas encore envoyée. */
    @Transactional(readOnly = true)
    public OfferView myOffer(Actor actor, UUID campaignCreatorId) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only creators have campaign offers");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, false);
        if (!p.creator().isOfferSent()) {
            throw new com.yougc.exception.ResourceNotFoundException("campaign creator", campaignCreatorId);
        }
        return view(p.creator(), p.campaign());
    }

    private OfferView view(CampaignCreator cc, UgcCampaign campaign) {
        UgcBrief brief = briefs.findByCampaignId(campaign.getId()).orElse(null);
        String brand = brandRepository.findById(campaign.getBrandId()).map(b -> b.getCompanyName()).orElse("");
        ShippingStatus shipping = shippings.findByCampaignCreatorId(cc.getId()).map(s -> s.getStatus()).orElse(null);
        return view(cc, campaign, brief, brand, shipping);
    }

    private OfferView view(CampaignCreator cc, UgcCampaign campaign, UgcBrief brief, String brand, ShippingStatus shipping) {
        return new OfferView(cc.getId(), campaign.getId(), campaign.getName(), brand, campaign.getObjective(), campaign.getProductType(),
                campaign.getTone(), brief == null ? null : brief.getGeneratedText(), brief == null ? null : brief.getGuidelines(),
                cc.getPrice(), cc.getStatus(), campaign.isShipsProduct(), campaign.getStartDate(), campaign.getEndDate(),
                cc.getOfferedAt(), cc.getOfferExpiresAt(), cc.getDeliveryDeadline(), shipping);
    }
}
