package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.enums.FileScanStatus;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.UgcDtos.UgcDeliverableRequest;
import com.yougc.dto.UgcDtos.UgcDeliverableView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcDeliverable;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.DeliverableStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.MediaType;
import com.yougc.enums.ShippingStatus;
import com.yougc.enums.UserType;
import com.yougc.event.UgcEvents.DeadlineReminderDueEvent;
import com.yougc.event.UgcEvents.UgcDeliverableApprovedEvent;
import com.yougc.event.UgcEvents.UgcDeliverableSubmittedEvent;
import com.yougc.event.UgcEvents.UgcRevisionRequestedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.UgcDeliverableRepository;
import com.yougc.repository.UgcShippingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Livraison par créateur de campagne (M12) : DRAFT → révisions → FINAL (RAW en option). L'approbation du FINAL libère
 * la part du créateur ({@link EscrowService#releaseCampaignCreator}) et le fait passer DELIVERED → PAID. Sans
 * réponse de la marque, l'approbation est automatique après {@code auto_approve_days}.
 */
@Service
public class UgcDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(UgcDeliveryService.class);
    private static final Set<CampaignStatus> OPEN_CAMPAIGN = EnumSet.of(CampaignStatus.ACTIVE, CampaignStatus.REVIEWING);

    private final UgcDeliverableRepository deliverables;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcShippingRepository shippings;
    private final UgcCampaignService campaigns;
    private final UgcDeliverableStateMachine machine;
    private final CampaignCreatorStateMachine creatorMachine;
    private final EscrowService escrow;
    private final StorageService storage;
    private final FileService fileService;
    private final CampaignDisputeService campaignDisputes;
    private final PlatformSettingsService settings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public UgcDeliveryService(UgcDeliverableRepository deliverables, CampaignCreatorRepository campaignCreators,
                              UgcShippingRepository shippings, UgcCampaignService campaigns, UgcDeliverableStateMachine machine,
                              CampaignCreatorStateMachine creatorMachine, EscrowService escrow, StorageService storage,
                              FileService fileService, CampaignDisputeService campaignDisputes, PlatformSettingsService settings, ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
        this.deliverables = deliverables;
        this.campaignCreators = campaignCreators;
        this.shippings = shippings;
        this.campaigns = campaigns;
        this.machine = machine;
        this.creatorMachine = creatorMachine;
        this.escrow = escrow;
        this.storage = storage;
        this.fileService = fileService;
        this.campaignDisputes = campaignDisputes;
        this.settings = settings;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ envoi (créateur)

    /** URL pré-signée : type MIME et taille exacte signés ; le fichier va directement dans le stockage. */
    @Transactional(readOnly = true)
    public StorageService.PresignedUpload presign(Actor actor, UUID campaignCreatorId, PresignRequest request) {
        UgcCampaignService.Participation p = creatorParticipation(actor, campaignCreatorId, false);
        requireOpenForDelivery(p.campaign(), p.creator());
        storage.validate(request.contentType(), request.sizeBytes());
        return storage.presignUpload(keyPrefix(p.campaign().getId(), campaignCreatorId) + UUID.randomUUID() + "."
                + StorageService.extensionOf(request.contentType()), request.contentType(), request.sizeBytes());
    }

    @Transactional
    public UgcDeliverableView submit(Actor actor, UUID campaignCreatorId, UgcDeliverableRequest request) {
        UgcCampaignService.Participation p = creatorParticipation(actor, campaignCreatorId, true);
        CampaignCreator cc = p.creator();
        UgcCampaign campaign = p.campaign();
        requireOpenForDelivery(campaign, cc);

        String key = request.storageKey();
        if (!key.startsWith(keyPrefix(campaign.getId(), cc.getId())) || key.contains("..")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FOREIGN_STORAGE_KEY", "This file does not belong to your delivery");
        }
        if (deliverables.existsByStorageKey(key)) {
            throw new ConflictException("FILE_ALREADY_SUBMITTED", "This file was already submitted");
        }
        StorageService.StoredObject object = storage.head(key).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                "UPLOAD_NOT_FOUND", "No uploaded file found for " + key + "; upload it with the pre-signed URL first"));
        MediaType mediaType = storage.validate(object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes());
        long size = object.sizeBytes() == null ? 0 : object.sizeBytes();
        fileService.register(actor.userId(), key, object.contentType(), size, com.yougc.enums.FilePurpose.UGC_DELIVERABLE);
        Instant now = clock.instant();
        String url = storage.publicUrl(key);

        UgcDeliverable saved;
        if (request.type() == DeliverableType.RAW) {
            saved = deliverables.saveAndFlush(new UgcDeliverable(cc.getId(), DeliverableType.RAW, url, key, mediaType, size, now));
            machine.transition(saved, DeliverableStatus.APPROVED); // les RAW ne sont pas relus
            saved.recordReview("RAW files are not reviewed", now);
        } else {
            saved = submitSlot(cc, request.type(), url, key, mediaType, size, now);
        }
        deliverables.flush();
        events.publishEvent(new UgcDeliverableSubmittedEvent(campaign.getId(), cc.getId(), saved.getId(), saved.getType().name()));
        if (request.type() == DeliverableType.FINAL) {
            campaigns.refreshProgress(campaign.getId());
        }
        return view(saved);
    }

    /** DRAFT et FINAL : un seul de chaque ; un nouveau fichier n'est accepté qu'après une demande de révision. */
    private UgcDeliverable submitSlot(CampaignCreator cc, DeliverableType type, String url, String key, MediaType mediaType,
                                      long size, Instant now) {
        UgcDeliverable draft = deliverables.findByCampaignCreatorIdAndType(cc.getId(), DeliverableType.DRAFT).orElse(null);
        UgcDeliverable current = type == DeliverableType.DRAFT ? draft
                : deliverables.findByCampaignCreatorIdAndType(cc.getId(), DeliverableType.FINAL).orElse(null);
        if (type == DeliverableType.DRAFT && deliverables.findByCampaignCreatorIdAndType(cc.getId(), DeliverableType.FINAL).isPresent()) {
            throw new ConflictException("DRAFT_AFTER_FINAL", "The FINAL content was already submitted: a DRAFT is no longer expected");
        }
        if (type == DeliverableType.FINAL && draft != null && draft.getStatus() != DeliverableStatus.APPROVED) {
            throw new ConflictException("DRAFT_NOT_APPROVED", "The DRAFT must be approved (it is " + draft.getStatus() + ") before the FINAL");
        }
        if (current == null) {
            return deliverables.saveAndFlush(new UgcDeliverable(cc.getId(), type, url, key, mediaType, size, now));
        }
        if (current.getStatus() != DeliverableStatus.REVISION) {
            throw new ConflictException("DELIVERABLE_NOT_OPEN", "The " + type + " content is " + current.getStatus()
                    + ": a new file is only accepted after a revision request");
        }
        UgcDeliverable locked = deliverables.findByIdForUpdate(current.getId()).orElseThrow();
        machine.transition(locked, DeliverableStatus.PENDING);
        locked.replaceFile(url, key, mediaType, size, now);
        return locked;
    }

    // ------------------------------------------------------------------ revue (marque)

    @Transactional
    public UgcDeliverableView approve(Actor actor, UUID deliverableId) {
        requireBrand(actor);
        return view(doApprove(actor, deliverableId, false));
    }

    private UgcDeliverable doApprove(Actor actor, UUID deliverableId, boolean automatic) {
        UgcDeliverable probe = deliverables.findById(deliverableId).orElseThrow(() -> new ResourceNotFoundException("content", deliverableId));
        // Ordre des verrous : campagne → créateur de campagne → contenu → paiement (jamais l'inverse).
        UgcCampaignService.Participation p = campaigns.participation(actor, probe.getCampaignCreatorId(), true);
        UgcDeliverable d = deliverables.findByIdForUpdate(deliverableId).orElseThrow();
        if (d.getType() == DeliverableType.RAW) {
            throw new ConflictException("RAW_NOT_REVIEWED", "RAW files are not reviewed");
        }
        requireCampaignOpen(p.campaign());
        if (campaignDisputes.isFrozen(p.creator().getId())) {
            throw new ConflictException("FUNDS_FROZEN", "This creator's share is frozen by a dispute");
        }
        fileService.requireClean(List.of(d.getStorageKey())); // jamais de validation (donc de paiement) d'un fichier non analysé
        machine.transition(d, DeliverableStatus.APPROVED);
        d.recordReview(null, clock.instant());
        CampaignCreator cc = p.creator();
        if (d.getType() == DeliverableType.FINAL) {
            creatorMachine.transition(cc, CreatorCampaignStatus.DELIVERED);
            campaignCreators.flush();
            escrow.releaseCampaignCreator(p.campaign().getId(), cc.getCreatorId());
            creatorMachine.transition(cc, CreatorCampaignStatus.PAID);
            campaignCreators.flush();
            campaigns.refreshProgress(p.campaign().getId());
        }
        deliverables.flush();
        // Publié en dernier : les écouteurs (scores, notifications) voient le créateur déjà DELIVERED / PAID.
        events.publishEvent(new UgcDeliverableApprovedEvent(p.campaign().getId(), cc.getId(), d.getId(), cc.getCreatorId(),
                d.getType().name(), automatic));
        return d;
    }

    @Transactional
    public UgcDeliverableView requestRevision(Actor actor, UUID deliverableId, String comment) {
        requireBrand(actor);
        UgcDeliverable probe = deliverables.findById(deliverableId).orElseThrow(() -> new ResourceNotFoundException("content", deliverableId));
        UgcCampaignService.Participation p = campaigns.participation(actor, probe.getCampaignCreatorId(), true);
        UgcDeliverable d = deliverables.findByIdForUpdate(deliverableId).orElseThrow();
        if (d.getType() == DeliverableType.RAW) {
            throw new ConflictException("RAW_NOT_REVIEWED", "RAW files are not reviewed");
        }
        requireCampaignOpen(p.campaign());
        machine.transition(d, DeliverableStatus.REVISION);
        int max = maxRevisions();
        if (d.getRevisionCount() >= max) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REVISION_LIMIT_REACHED",
                    "The limit of " + max + " revision(s) per content is reached: approve it or contact support");
        }
        d.incrementRevisions();
        d.recordReview(comment, clock.instant());
        deliverables.flush();
        events.publishEvent(new UgcRevisionRequestedEvent(p.campaign().getId(), p.creator().getId(), d.getId(),
                p.creator().getCreatorId(), d.getRevisionCount()));
        return view(d);
    }

    // ------------------------------------------------------------------ lecture

    /** Les RAW ne sont visibles de la marque qu'une fois le créateur payé. */
    @Transactional(readOnly = true)
    public List<UgcDeliverableView> list(Actor actor, UUID campaignCreatorId) {
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, false);
        boolean showRaw = !actor.isBrand() || p.creator().getStatus() == CreatorCampaignStatus.PAID;
        int max = maxRevisions(); // lu une seule fois : pas une requête par fichier
        List<UgcDeliverable> visible = deliverables.findByCampaignCreatorIdOrderByUploadedAtAsc(campaignCreatorId).stream()
                .filter(d -> showRaw || d.getType() != DeliverableType.RAW).toList();
        Map<String, FileScanStatus> statuses = fileService.statuses(visible.stream().map(UgcDeliverable::getStorageKey).toList());
        return visible.stream().map(d -> view(d, max, statuses.get(d.getStorageKey()))).toList();
    }

    private UgcDeliverableView view(UgcDeliverable d) {
        return view(d, maxRevisions(), fileService.statuses(List.of(d.getStorageKey())).get(d.getStorageKey()));
    }

    private UgcDeliverableView view(UgcDeliverable d, int maxRevisions, FileScanStatus scan) {
        return new UgcDeliverableView(d.getId(), d.getCampaignCreatorId(), d.getType(), fileService.downloadUrl(d.getStorageKey(), scan),
                d.getMediaType(), d.getSizeBytes(), d.getStatus(), d.getRevisionCount(), maxRevisions, d.getReviewComment(),
                d.getUploadedAt(), d.getReviewedAt(), scan);
    }

    // ------------------------------------------------------------------ tâches planifiées

    /** Approbation automatique des contenus sans réponse après {@code auto_approve_days}. @return nombre traité */
    public int autoApproveDue() {
        Instant cutoff = clock.instant().minus(settings.getDays(PlatformSettingsService.Keys.AUTO_APPROVE_DAYS));
        List<UUID> ids = tx.execute(s -> deliverables.findIdsPendingSince(cutoff));
        Actor system = new Actor(null, UserType.ADMIN);
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                tx.executeWithoutResult(s -> doApprove(system, id, true));
                done++;
            } catch (ConflictException | ApiException e) {
                log.info("Content {} not auto-approved yet: {}", id, e.getMessage()); // analyse antivirus en cours ou fichier infecté
            } catch (RuntimeException e) {
                log.error("Could not auto-approve content {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    /**
     * Rappels d'échéance (48 h et 24 h avant {@code delivery_deadline}) pour les créateurs qui n'ont pas encore livré
     * leur FINAL. Un rappel par palier. @return nombre de rappels envoyés
     */
    public int sendDeadlineReminders() {
        Instant now = clock.instant();
        List<Integer> hours = Arrays.stream(settings.getString(PlatformSettingsService.Keys.DEADLINE_REMINDER_HOURS).split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Integer::parseInt).collect(Collectors.toList());
        List<UUID> ids = tx.execute(s -> campaignCreators.findIdsAwaitingDelivery());
        int sent = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                Boolean ok = tx.execute(s -> remind(id, now, hours));
                sent += Boolean.TRUE.equals(ok) ? 1 : 0;
            } catch (RuntimeException e) {
                log.error("Could not send a reminder for campaign creator {}: {}", id, e.getMessage());
            }
        }
        return sent;
    }

    private boolean remind(UUID campaignCreatorId, Instant now, List<Integer> hours) {
        CampaignCreator cc = campaignCreators.findByIdForUpdate(campaignCreatorId).orElse(null);
        if (cc == null || cc.getStatus() != CreatorCampaignStatus.ACCEPTED || cc.getDeliveryDeadline() == null
                || !now.isBefore(cc.getDeliveryDeadline())) {
            return false;
        }
        if (deliverables.findByCampaignCreatorIdAndType(cc.getId(), DeliverableType.FINAL).isPresent()) {
            return false;
        }
        Instant deadline = cc.getDeliveryDeadline();
        Integer due = hours.stream().filter(h -> !now.isBefore(deadline.minus(Duration.ofHours(h)))).min(Integer::compare).orElse(null);
        if (due == null || (cc.getLastReminderHours() != null && due >= cc.getLastReminderHours())) {
            return false;
        }
        cc.recordReminder(due);
        events.publishEvent(new DeadlineReminderDueEvent(cc.getCampaignId(), cc.getId(), cc.getCreatorId(), due));
        return true;
    }

    // ------------------------------------------------------------------ règles communes

    private UgcCampaignService.Participation creatorParticipation(Actor actor, UUID campaignCreatorId, boolean lock) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the creator of the campaign delivers content");
        }
        return campaigns.participation(actor, campaignCreatorId, lock);
    }

    private static void requireBrand(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand reviews the content");
        }
    }

    private void requireCampaignOpen(UgcCampaign campaign) {
        if (!OPEN_CAMPAIGN.contains(campaign.getStatus())) {
            throw new ConflictException("CAMPAIGN_NOT_ACTIVE", "The campaign is " + campaign.getStatus() + ": content cannot be reviewed");
        }
    }

    /** Livraison possible : créateur ACCEPTED, campagne financée, produit reçu quand il est envoyé. */
    private void requireOpenForDelivery(UgcCampaign campaign, CampaignCreator cc) {
        requireCampaignOpen(campaign);
        if (cc.getStatus() != CreatorCampaignStatus.ACCEPTED) {
            throw new ConflictException("NOT_DELIVERABLE", "This participation is " + cc.getStatus() + ": no more content is expected");
        }
        if (campaign.isShipsProduct() && shippings.findByCampaignCreatorId(cc.getId()).map(s -> s.getStatus()).orElse(null) != ShippingStatus.RECEIVED) {
            throw new ConflictException("PRODUCT_NOT_RECEIVED", "Confirm the reception of the product before delivering content");
        }
    }

    private int maxRevisions() {
        return settings.getInt(PlatformSettingsService.Keys.MAX_REVISIONS);
    }

    private static String keyPrefix(UUID campaignId, UUID campaignCreatorId) {
        return "ugc/" + campaignId + "/" + campaignCreatorId + "/";
    }

    /** Pour les tests : contenus d'un créateur de campagne, par type. */
    @Transactional(readOnly = true)
    public Map<DeliverableType, DeliverableStatus> statusByType(UUID campaignCreatorId) {
        return deliverables.findByCampaignCreatorIdOrderByUploadedAtAsc(campaignCreatorId).stream()
                .collect(Collectors.toMap(UgcDeliverable::getType, UgcDeliverable::getStatus, (a, b) -> b));
    }
}
