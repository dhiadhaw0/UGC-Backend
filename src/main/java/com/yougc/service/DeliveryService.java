package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.DeliveryDtos.DeliveryFileRequest;
import com.yougc.dto.DeliveryDtos.DeliveryFileView;
import com.yougc.dto.DeliveryDtos.DeliveryView;
import com.yougc.dto.DeliveryDtos.SubmitDeliveryRequest;
import com.yougc.dto.PaymentDtos.MemberShare;
import com.yougc.entity.Booking;
import com.yougc.entity.Brief;
import com.yougc.entity.Delivery;
import com.yougc.entity.DeliveryFile;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.DeliveryStatus;
import com.yougc.enums.FileScanStatus;
import com.yougc.enums.MediaType;
import com.yougc.event.DeliveryEvents.DeliveryApprovedEvent;
import com.yougc.event.DeliveryEvents.DeliverySubmittedEvent;
import com.yougc.event.DeliveryEvents.RevisionRequestedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BriefRepository;
import com.yougc.repository.DeliveryFileRepository;
import com.yougc.repository.DeliveryRepository;
import com.yougc.repository.PaymentSplitRepository;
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
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Livraison et validation (M11). Chaque créateur d'un booking confirmé a une livraison : il envoie ses fichiers par
 * URL pré-signée puis la soumet ; la marque approuve (le séquestre du créateur est alors libéré) ou demande une révision
 * (plafonnée). Sans réponse de la marque, l'approbation est automatique après {@code auto_approve_days}.
 */
@Service
public class DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);
    private static final Set<BookingStatus> ACTIVE = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.IN_PROGRESS, BookingStatus.DELIVERED);

    private final DeliveryRepository deliveries;
    private final DeliveryFileRepository files;
    private final PaymentSplitRepository splits;
    private final BriefRepository briefs;
    private final BookingService bookings;
    private final CreatorProfileService creatorProfiles;
    private final StorageService storage;
    private final FileService fileService;
    private final EscrowService escrow;
    private final DeliveryStateMachine machine;
    private final PlatformSettingsService settings;
    private final NotificationService notifications;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DeliveryService(DeliveryRepository deliveries, DeliveryFileRepository files, PaymentSplitRepository splits,
                           BriefRepository briefs, BookingService bookings, CreatorProfileService creatorProfiles,
                           StorageService storage, FileService fileService, EscrowService escrow, DeliveryStateMachine machine,
                           PlatformSettingsService settings, NotificationService notifications,
                           ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
        this.deliveries = deliveries;
        this.files = files;
        this.splits = splits;
        this.briefs = briefs;
        this.bookings = bookings;
        this.creatorProfiles = creatorProfiles;
        this.storage = storage;
        this.fileService = fileService;
        this.escrow = escrow;
        this.machine = machine;
        this.settings = settings;
        this.notifications = notifications;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ création (BookingConfirmedEvent)

    /** Une livraison par créateur ayant accepté (idempotent). */
    @Transactional
    public void createForBooking(UUID bookingId) {
        for (MemberShare share : bookings.acceptedShares(bookingId)) {
            if (deliveries.findByBookingIdAndCreatorId(bookingId, share.creatorId()).isEmpty()) {
                deliveries.save(new Delivery(bookingId, share.creatorId()));
            }
        }
    }

    // ------------------------------------------------------------------ upload et soumission (créateur)

    /** URL pré-signée : le type MIME et la taille exacte sont signés ; le fichier va directement dans le stockage. */
    @Transactional(readOnly = true)
    public StorageService.PresignedUpload presign(Actor actor, UUID bookingId, PresignRequest request) {
        UUID creatorId = requireCreator(actor);
        Booking booking = bookings.requireAccess(actor, bookingId);
        Delivery delivery = deliveries.findByBookingIdAndCreatorId(bookingId, creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("delivery", bookingId));
        requireOpen(booking, delivery);
        storage.validate(request.contentType(), request.sizeBytes());
        return storage.presignUpload(keyPrefix(bookingId, creatorId) + UUID.randomUUID() + "." + StorageService.extensionOf(request.contentType()),
                request.contentType(), request.sizeBytes());
    }

    @Transactional
    public DeliveryView submit(Actor actor, UUID bookingId, SubmitDeliveryRequest request) {
        UUID creatorId = requireCreator(actor);
        Booking booking = bookings.requireAccess(actor, bookingId);
        UUID deliveryId = deliveries.findByBookingIdAndCreatorId(bookingId, creatorId).map(Delivery::getId)
                .orElseThrow(() -> new ResourceNotFoundException("delivery", bookingId));
        Delivery delivery = deliveries.findByIdForUpdate(deliveryId).orElseThrow(); // verrou posé avant le chargement
        requireOpen(booking, delivery);

        String prefix = keyPrefix(bookingId, creatorId);
        Set<String> seen = new HashSet<>();
        boolean reviewable = false;
        Instant now = clock.instant();
        for (DeliveryFileRequest f : request.files()) {
            if (!f.storageKey().startsWith(prefix) || f.storageKey().contains("..")) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FOREIGN_STORAGE_KEY", "This file does not belong to your delivery");
            }
            if (!seen.add(f.storageKey()) || files.existsByStorageKey(f.storageKey())) {
                throw new ConflictException("FILE_ALREADY_SUBMITTED", "This file was already submitted");
            }
            StorageService.StoredObject object = storage.head(f.storageKey())
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UPLOAD_NOT_FOUND",
                            "No uploaded file found for " + f.storageKey() + "; upload it with the pre-signed URL first"));
            MediaType mediaType = storage.validate(object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes());
            fileService.register(actor.userId(), f.storageKey(), object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes(),
                    com.yougc.enums.FilePurpose.DELIVERY);
            files.save(new DeliveryFile(delivery.getId(), storage.publicUrl(f.storageKey()), f.storageKey(), f.fileType(),
                    mediaType, object.sizeBytes(), now));
            reviewable |= f.fileType() != DeliverableType.RAW;
        }
        if (!reviewable) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOTHING_TO_REVIEW",
                    "Submit at least one DRAFT or FINAL file (RAW files alone cannot be reviewed)");
        }
        machine.transition(delivery, DeliveryStatus.UPLOADED);
        machine.transition(delivery, DeliveryStatus.UNDER_REVIEW);
        delivery.recordSubmission(now);
        deliveries.flush();

        bookings.startProduction(bookingId, actor.userId()); // premier upload : CONFIRMED → IN_PROGRESS
        boolean allSubmitted = deliveries.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .allMatch(d -> d.getStatus() == DeliveryStatus.UNDER_REVIEW || d.getStatus() == DeliveryStatus.APPROVED);
        if (allSubmitted) {
            bookings.markDelivered(bookingId);
        }
        events.publishEvent(new DeliverySubmittedEvent(bookingId, delivery.getId(), creatorId));
        return view(delivery, actor);
    }

    private void requireOpen(Booking booking, Delivery delivery) {
        if (!ACTIVE.contains(booking.getStatus())) {
            throw new ConflictException("BOOKING_NOT_ACTIVE", "Deliveries are only accepted on an active booking (status " + booking.getStatus() + ")");
        }
        if (delivery.getStatus() != DeliveryStatus.PENDING && delivery.getStatus() != DeliveryStatus.REVISION_REQUESTED) {
            throw new ConflictException("DELIVERY_NOT_OPEN", "This delivery is " + delivery.getStatus() + " and cannot receive new files");
        }
    }

    // ------------------------------------------------------------------ revue (marque)

    @Transactional
    public DeliveryView approve(Actor actor, UUID deliveryId) {
        return doApprove(actor, deliveryId, false);
    }

    private DeliveryView doApprove(Actor actor, UUID deliveryId, boolean automatic) {
        Delivery delivery = deliveries.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("delivery", deliveryId));
        if (!automatic) {
            requireBrand(actor, delivery.getBookingId());
        }
        // jamais de validation (donc de libération du séquestre) tant qu'un fichier n'est pas analysé et sain
        fileService.requireClean(files.findByDeliveryIdInOrderByUploadedAtAsc(List.of(delivery.getId())).stream()
                .map(DeliveryFile::getStorageKey).toList());
        machine.transition(delivery, DeliveryStatus.APPROVED);
        delivery.recordReview(clock.instant(), automatic ? "Auto-approved: no answer from the brand" : null);
        deliveries.flush();

        escrow.release(delivery.getBookingId(), delivery.getCreatorId()); // le séquestre du créateur est libéré
        boolean allApproved = deliveries.findByBookingIdOrderByCreatedAtAsc(delivery.getBookingId()).stream()
                .allMatch(d -> d.getStatus() == DeliveryStatus.APPROVED);
        if (allApproved) {
            bookings.complete(delivery.getBookingId());
        }
        events.publishEvent(new DeliveryApprovedEvent(delivery.getBookingId(), delivery.getId(), delivery.getCreatorId(), automatic));
        return view(delivery, actor == null ? new Actor(null, com.yougc.enums.UserType.ADMIN) : actor);
    }

    @Transactional
    public DeliveryView requestRevision(Actor actor, UUID deliveryId, String comment) {
        Delivery delivery = deliveries.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("delivery", deliveryId));
        requireBrand(actor, delivery.getBookingId());
        if (delivery.getStatus() != DeliveryStatus.UNDER_REVIEW) {
            throw new com.yougc.exception.IllegalStateTransitionException("Delivery", delivery.getStatus(), DeliveryStatus.REVISION_REQUESTED);
        }
        int max = maxRevisions();
        if (delivery.getRevisionCount() >= max) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REVISION_LIMIT_REACHED",
                    "The " + max + " revisions included were used: approve the delivery, negotiate with the creator or open a dispute");
        }
        machine.transition(delivery, DeliveryStatus.REVISION_REQUESTED);
        delivery.incrementRevisions();
        delivery.recordReview(clock.instant(), comment);
        deliveries.flush();
        events.publishEvent(new RevisionRequestedEvent(delivery.getBookingId(), delivery.getId(), delivery.getCreatorId(),
                delivery.getRevisionCount()));
        return view(delivery, actor);
    }

    private void requireBrand(Actor actor, UUID bookingId) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand reviews deliveries");
        }
        bookings.requireAccess(actor, bookingId); // 404 si ce n'est pas SON booking
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<DeliveryView> list(Actor actor, UUID bookingId) {
        bookings.requireAccess(actor, bookingId);
        UUID viewerCreator = actor.isCreator() ? creatorProfiles.creatorIdOf(actor.userId()) : null;
        List<Delivery> mine = deliveries.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(d -> viewerCreator == null || d.getCreatorId().equals(viewerCreator)).toList();
        // Fichiers de toutes les livraisons en une requête, plafond de révisions lu une seule fois (pas de N+1).
        List<DeliveryFile> allFiles = mine.isEmpty() ? List.of()
                : files.findByDeliveryIdInOrderByUploadedAtAsc(mine.stream().map(Delivery::getId).toList());
        Map<UUID, List<DeliveryFile>> filesByDelivery = allFiles.stream().collect(Collectors.groupingBy(DeliveryFile::getDeliveryId));
        Map<String, FileScanStatus> scans = fileService.statuses(allFiles.stream().map(DeliveryFile::getStorageKey).toList());
        int max = maxRevisions();
        return mine.stream().map(d -> view(d, actor, filesByDelivery.getOrDefault(d.getId(), List.of()), max, scans)).toList();
    }

    /** RAW : visibles par le créateur et l'admin ; par la marque seulement une fois le paiement du créateur libéré. */
    private DeliveryView view(Delivery d, Actor actor) {
        List<DeliveryFile> deliveryFiles = files.findByDeliveryIdInOrderByUploadedAtAsc(List.of(d.getId()));
        return view(d, actor, deliveryFiles, maxRevisions(), fileService.statuses(deliveryFiles.stream().map(DeliveryFile::getStorageKey).toList()));
    }

    private DeliveryView view(Delivery d, Actor actor, List<DeliveryFile> deliveryFiles, int maxRevisions, Map<String, FileScanStatus> scans) {
        boolean showRaw = !actor.isBrand() || splits.isReleased(d.getBookingId(), d.getCreatorId());
        List<DeliveryFileView> fileViews = deliveryFiles.stream()
                .filter(f -> showRaw || f.getFileType() != DeliverableType.RAW)
                .map(f -> new DeliveryFileView(f.getId(), fileService.downloadUrl(f.getStorageKey(), scans.get(f.getStorageKey())), f.getFileType(),
                        f.getMediaType(), f.getSizeBytes(), f.getUploadedAt(), scans.get(f.getStorageKey())))
                .toList();
        return new DeliveryView(d.getId(), d.getBookingId(), d.getCreatorId(), d.getStatus(), d.getSubmittedAt(),
                d.getReviewedAt(), d.getReviewComment(), d.getRevisionCount(), maxRevisions, fileViews);
    }

    // ------------------------------------------------------------------ tâches planifiées

    /** Approbation automatique des livraisons sans réponse après {@code auto_approve_days}. @return nombre traité. */
    public int autoApproveDue() {
        Instant cutoff = clock.instant().minus(settings.getDays(PlatformSettingsService.Keys.AUTO_APPROVE_DAYS));
        List<UUID> ids = tx.execute(s -> deliveries.findIdsUnderReviewSince(cutoff));
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                tx.executeWithoutResult(s -> doApprove(null, id, true));
                done++;
            } catch (ConflictException | ApiException e) {
                log.info("Delivery {} not auto-approved yet: {}", id, e.getMessage()); // analyse antivirus en cours ou fichier infecté
            } catch (RuntimeException e) {
                log.error("Could not auto-approve delivery {}: {}", id, e.getMessage());
            }
        }
        return done;
    }

    /**
     * Rappels d'échéance (48 h et 24 h avant la fin de la timeline du brief) pour les livraisons encore à faire.
     * Un rappel n'est envoyé qu'une fois par palier (le plus proche franchi).
     * @return nombre de rappels envoyés
     */
    public int sendDeadlineReminders() {
        Instant now = clock.instant();
        List<Integer> hours = reminderHours();
        List<UUID> ids = tx.execute(s -> deliveries.findByStatusIn(EnumSet.of(DeliveryStatus.PENDING, DeliveryStatus.REVISION_REQUESTED))
                .stream().map(Delivery::getId).toList());
        int sent = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                Boolean ok = tx.execute(s -> remind(id, now, hours));
                sent += Boolean.TRUE.equals(ok) ? 1 : 0;
            } catch (RuntimeException e) {
                log.error("Could not send a reminder for delivery {}: {}", id, e.getMessage());
            }
        }
        return sent;
    }

    private boolean remind(UUID deliveryId, Instant now, List<Integer> hours) {
        Delivery d = deliveries.findByIdForUpdate(deliveryId).orElse(null);
        if (d == null || (d.getStatus() != DeliveryStatus.PENDING && d.getStatus() != DeliveryStatus.REVISION_REQUESTED)) {
            return false;
        }
        Booking booking = bookings.requireAccess(new Actor(null, com.yougc.enums.UserType.ADMIN), d.getBookingId());
        Brief brief = booking.getBriefId() == null ? null : briefs.findById(booking.getBriefId()).orElse(null);
        if (brief == null || brief.getTimelineEnd() == null || !ACTIVE.contains(booking.getStatus())) {
            return false;
        }
        Instant deadline = brief.getTimelineEnd().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        if (!now.isBefore(deadline)) {
            return false;
        }
        Integer due = hours.stream().filter(h -> !now.isBefore(deadline.minus(Duration.ofHours(h)))).min(Integer::compare).orElse(null);
        if (due == null || (d.getLastReminderHours() != null && due >= d.getLastReminderHours())) {
            return false;
        }
        d.recordReminder(due);
        UUID userId = creatorProfiles.userIdOfCreator(d.getCreatorId());
        notifications.notify(userId, com.yougc.enums.NotificationType.DEADLINE_REMINDER, due + " h",
                Map.of("bookingId", booking.getId().toString(), "deliveryId", d.getId().toString(), "hoursBefore", due));
        return true;
    }

    private List<Integer> reminderHours() {
        return java.util.Arrays.stream(settings.getString(PlatformSettingsService.Keys.DEADLINE_REMINDER_HOURS).split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Integer::parseInt).collect(Collectors.toList());
    }

    private int maxRevisions() {
        return settings.getInt(PlatformSettingsService.Keys.MAX_REVISIONS);
    }

    private UUID requireCreator(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a creator of the booking can deliver files");
        }
        return creatorProfiles.creatorIdOf(actor.userId());
    }

    private static String keyPrefix(UUID bookingId, UUID creatorId) {
        return "bookings/" + bookingId + "/" + creatorId + "/";
    }

    /** Pour les tests : id de la livraison d'un créateur. */
    @Transactional(readOnly = true)
    public Map<UUID, UUID> deliveryIdsByCreator(UUID bookingId) {
        return deliveries.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .collect(Collectors.toMap(Delivery::getCreatorId, Delivery::getId, (a, b) -> a, java.util.LinkedHashMap::new));
    }
}
