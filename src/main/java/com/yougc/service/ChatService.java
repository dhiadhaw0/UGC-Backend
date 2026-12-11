package com.yougc.service;

import com.yougc.dto.ChatDtos.ChatEventView;
import com.yougc.dto.ChatDtos.ConversationView;
import com.yougc.dto.ChatDtos.MessageView;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Booking;
import com.yougc.entity.Brand;
import com.yougc.entity.Conversation;
import com.yougc.entity.ConversationParticipant;
import com.yougc.entity.Creator;
import com.yougc.entity.Message;
import com.yougc.enums.FilePurpose;
import com.yougc.enums.FileScanStatus;
import com.yougc.enums.MemberInviteStatus;
import com.yougc.enums.MessageType;
import com.yougc.event.ChatMessageSentEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.BookingRepository;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.ConversationParticipantRepository;
import com.yougc.repository.ConversationRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.MessageRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Messagerie (M09) : une conversation de groupe par booking (ouverte à la confirmation) et une par campagne UGC (ouverte à
 * l'activation). Seuls les participants (la marque et les créateurs ayant accepté) lisent et écrivent ; une conversation
 * d'autrui est introuvable (404). Les pièces jointes passent par le stockage et l'antivirus (table {@code files}) : une
 * URL externe n'est jamais acceptée, et le lien de téléchargement n'est servi qu'une fois le fichier sain.
 */
@Service
public class ChatService {

    static final String TOPIC_PREFIX = "/topic/conversations/";
    private static final int MAX_CONTENT = 4000;

    private final ConversationRepository conversations;
    private final ConversationParticipantRepository participants;
    private final MessageRepository messages;
    private final BookingRepository bookings;
    private final BookingMemberRepository bookingMembers;
    private final BrandRepository brands;
    private final CreatorRepository creators;
    private final FileService fileService;
    private final StorageService storage;
    private final ChatRelay relay;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ChatService(ConversationRepository conversations, ConversationParticipantRepository participants,
                       MessageRepository messages, BookingRepository bookings, BookingMemberRepository bookingMembers,
                       BrandRepository brands, CreatorRepository creators, FileService fileService, StorageService storage,
                       ChatRelay relay, ApplicationEventPublisher events, Clock clock) {
        this.conversations = conversations;
        this.participants = participants;
        this.messages = messages;
        this.bookings = bookings;
        this.bookingMembers = bookingMembers;
        this.brands = brands;
        this.creators = creators;
        this.fileService = fileService;
        this.storage = storage;
        this.relay = relay;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ ouverture

    /** Crée la conversation du booking (idempotent) avec la marque et les créateurs qui ont accepté. */
    @Transactional
    public void openConversation(UUID bookingId) {
        if (conversations.findByBookingId(bookingId).isPresent()) {
            return;
        }
        Booking booking = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("booking", bookingId));
        Conversation conversation = conversations.saveAndFlush(new Conversation(bookingId));
        Set<UUID> userIds = new LinkedHashSet<>();
        brands.findById(booking.getBrandId()).map(Brand::getUserId).ifPresent(userIds::add);
        bookingMembers.findByBookingIdOrderByCreatedAtAsc(bookingId).stream()
                .filter(m -> m.getInviteStatus() == MemberInviteStatus.ACCEPTED)
                .map(m -> creators.findById(m.getCreatorId()).map(Creator::getUserId).orElse(null))
                .filter(Objects::nonNull)
                .forEach(userIds::add);
        join(conversation, userIds,
                "Réservation confirmée : la conversation est ouverte. / Booking confirmed: the conversation is open.");
    }

    /** Crée la conversation d'une campagne UGC à son activation (idempotent) : la marque et les créateurs de l'équipe. */
    @Transactional
    public void openCampaignConversation(UUID campaignId, UUID brandUserId, Collection<UUID> creatorUserIds) {
        if (conversations.findByUgcCampaignId(campaignId).isPresent()) {
            return;
        }
        Conversation conversation = conversations.saveAndFlush(Conversation.forCampaign(campaignId));
        Set<UUID> userIds = new LinkedHashSet<>();
        userIds.add(brandUserId);
        userIds.addAll(creatorUserIds);
        join(conversation, userIds,
                "Campagne activée : la conversation de l'équipe est ouverte. / Campaign active: the team conversation is open.");
    }

    /** Conversation de négociation d'un devis (idempotent) : la marque et le créateur, avant toute réservation. */
    @Transactional
    public UUID openQuoteConversation(UUID quoteId, UUID brandUserId, UUID creatorUserId) {
        Conversation existing = conversations.findByQuoteId(quoteId).orElse(null);
        if (existing != null) {
            return existing.getId();
        }
        Conversation conversation = conversations.saveAndFlush(Conversation.forQuote(quoteId));
        join(conversation, new LinkedHashSet<>(List.of(brandUserId, creatorUserId)),
                "Demande de devis : discutez ici du besoin et du prix. / Quote request: discuss the need and the price here.");
        return conversation.getId();
    }

    @Transactional(readOnly = true)
    public UUID conversationOfQuote(UUID quoteId) {
        return conversations.findByQuoteId(quoteId).map(Conversation::getId).orElse(null);
    }

    @Transactional(readOnly = true)
    public UUID quoteOfConversation(UUID conversationId) {
        return conversations.findById(conversationId).map(Conversation::getQuoteId).orElse(null);
    }

    /** Un créateur retiré de la campagne quitte la conversation de l'équipe (il ne lit plus ce qui s'y dit). */
    @Transactional
    public void leaveCampaignConversation(UUID campaignId, UUID userId) {
        conversations.findByUgcCampaignId(campaignId)
                .flatMap(c -> participants.findByConversationIdAndUserId(c.getId(), userId))
                .ifPresent(participants::delete);
    }

    private void join(Conversation conversation, Set<UUID> userIds, String systemMessage) {
        Instant now = clock.instant();
        participants.saveAll(userIds.stream().map(u -> new ConversationParticipant(conversation.getId(), u, now)).toList());
        messages.save(new Message(conversation.getId(), null, systemMessage, MessageType.SYSTEM, null));
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<ConversationView> myConversations(UUID userId) {
        Map<UUID, String> names = new HashMap<>();
        return conversations.findOfParticipant(userId).stream().map(c -> {
            ConversationParticipant me = participants.findByConversationIdAndUserId(c.getId(), userId).orElseThrow();
            Instant since = me.getLastReadAt() != null ? me.getLastReadAt() : Instant.EPOCH;
            MessageView last = messages.findFirstByConversationIdOrderByCreatedAtDescIdDesc(c.getId())
                    .map(m -> toView(m, names, scansOf(List.of(m)))).orElse(null);
            return new ConversationView(c.getId(), c.getBookingId(), c.getUgcCampaignId(), last,
                    messages.countUnread(c.getId(), userId, since), c.getCreatedAt(), c.getQuoteId());
        }).toList();
    }

    /** Historique paginé, du plus récent au plus ancien. */
    @Transactional(readOnly = true)
    public PageResponse<MessageView> messages(UUID userId, UUID conversationId, Pageable pageable) {
        requireParticipant(userId, conversationId);
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Map<UUID, String> names = new HashMap<>();
        org.springframework.data.domain.Page<Message> page = messages.findByConversationId(conversationId, sorted);
        Map<String, FileScanStatus> scans = scansOf(page.getContent()); // une requête pour tous les fichiers de la page
        return PageResponse.from(page, m -> toView(m, names, scans));
    }

    // ------------------------------------------------------------------ écriture

    /** URL pré-signée pour une pièce jointe : réservée aux participants, type MIME et taille contrôlés. */
    @Transactional(readOnly = true)
    public StorageService.PresignedUpload presign(UUID userId, UUID conversationId, PresignRequest request) {
        requireParticipant(userId, conversationId);
        storage.validate(request.contentType(), request.sizeBytes());
        return storage.presignUpload(keyPrefix(conversationId, userId) + UUID.randomUUID() + "." + StorageService.extensionOf(request.contentType()),
                request.contentType(), request.sizeBytes());
    }

    /** Utilisé par REST et WebSocket : persiste, puis diffuse APRÈS validation de la transaction. */
    @Transactional
    public MessageView send(UUID userId, UUID conversationId, MessageType type, String content, String storageKey) {
        requireParticipant(userId, conversationId);
        if (type == null || type == MessageType.SYSTEM) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "messageType must be TEXT or FILE");
        }
        if (content != null && content.length() > MAX_CONTENT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "content is limited to " + MAX_CONTENT + " characters");
        }
        if (type == MessageType.TEXT && (content == null || content.isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "content is required for a TEXT message");
        }
        if (type == MessageType.TEXT && storageKey != null && !storageKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "storageKey is only allowed on a FILE message");
        }
        Message message;
        if (type == MessageType.FILE) {
            message = new Message(conversationId, userId, content, type, storage.publicUrl(registerAttachment(userId, conversationId, storageKey)),
                    storageKey);
        } else {
            message = new Message(conversationId, userId, content, type, null);
        }
        Message saved = messages.saveAndFlush(message);
        MessageView view = toView(saved, new HashMap<>(), scansOf(List.of(saved)));
        events.publishEvent(new ChatMessageSentEvent(conversationId, saved.getId(), userId));
        broadcastAfterCommit(conversationId,
                new ChatEventView(ChatEventView.Type.MESSAGE, conversationId, view, userId, saved.getCreatedAt()));
        return view;
    }

    /** Vérifie que la pièce jointe a été téléversée par cet utilisateur dans cette conversation, puis l'enregistre. */
    private String registerAttachment(UUID userId, UUID conversationId, String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "storageKey is required for a FILE message: upload the file with the pre-signed URL first");
        }
        if (!storageKey.startsWith(keyPrefix(conversationId, userId)) || storageKey.contains("..")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FOREIGN_STORAGE_KEY", "This file does not belong to you in this conversation");
        }
        StorageService.StoredObject object = storage.head(storageKey).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                "UPLOAD_NOT_FOUND", "No uploaded file found for this key; upload it with the pre-signed URL first"));
        storage.validate(object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes());
        if (messages.findByStorageKey(storageKey).isPresent()) {
            throw new com.yougc.exception.ConflictException("FILE_ALREADY_SUBMITTED", "This file was already sent");
        }
        fileService.register(userId, storageKey, object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes(), FilePurpose.CHAT);
        return storageKey;
    }

    /** Accusé de lecture : tout ce qui précède est lu ; diffusé aux autres participants. */
    @Transactional
    public void markRead(UUID userId, UUID conversationId) {
        ConversationParticipant me = participants.findByConversationIdAndUserId(conversationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("conversation", conversationId));
        // « Lu » = tout jusqu'au dernier message (jamais avant lui, même si l'horloge applicative et l'horodatage
        // des lignes diffèrent légèrement) : un message arrivé après cet instant restera bien non lu.
        Instant now = clock.instant();
        Instant lastMessageAt = messages.findFirstByConversationIdOrderByCreatedAtDescIdDesc(conversationId)
                .map(Message::getCreatedAt).orElse(now);
        Instant readUpTo = lastMessageAt.isAfter(now) ? lastMessageAt : now;
        me.markRead(readUpTo);
        broadcastAfterCommit(conversationId, new ChatEventView(ChatEventView.Type.READ, conversationId, null, userId, readUpTo));
    }

    // ------------------------------------------------------------------ modération et fichiers analysés

    /** Un message retiré par la modération n'est plus servi ; les abonnés reçoivent la version à jour. Idempotent. */
    @Transactional
    public Message hideMessage(UUID messageId, UUID moderatorId, String reason) {
        Message m = messages.findById(messageId).orElseThrow(() -> new ResourceNotFoundException("message", messageId));
        if (!m.isHidden()) {
            m.hide(moderatorId, reason, clock.instant());
            publishUpdate(m);
        }
        return m;
    }

    /** L'analyse d'une pièce jointe est terminée : les abonnés reçoivent le message avec son nouveau statut (et son lien si sain). */
    @Transactional
    public void refreshAttachment(String storageKey) {
        messages.findByStorageKey(storageKey).ifPresent(this::publishUpdate);
    }

    private void publishUpdate(Message m) {
        MessageView view = toView(m, new HashMap<>(), scansOf(List.of(m)));
        broadcastAfterCommit(m.getConversationId(),
                new ChatEventView(ChatEventView.Type.UPDATED, m.getConversationId(), view, null, clock.instant()));
    }

    /** Auteur et conversation d'un message (contrôles du signalement). */
    @Transactional(readOnly = true)
    public Message messageOf(UUID messageId) {
        return messages.findById(messageId).orElseThrow(() -> new ResourceNotFoundException("message", messageId));
    }

    /** Aperçu (200 caractères) de messages, pour la file de modération : une requête pour tous. */
    @Transactional(readOnly = true)
    public Map<UUID, String> previews(Collection<UUID> messageIds) {
        Map<UUID, String> out = new HashMap<>();
        if (messageIds.isEmpty()) {
            return out;
        }
        messages.findAllById(messageIds).forEach(m -> {
            String text = m.getContent() == null || m.getContent().isBlank() ? "[fichier]" : m.getContent();
            out.put(m.getId(), text.length() > 200 ? text.substring(0, 200) + "…" : text);
        });
        return out;
    }

    @Transactional(readOnly = true)
    public boolean isParticipant(UUID userId, UUID conversationId) {
        return participants.existsByConversationIdAndUserId(conversationId, userId);
    }

    /** Les autres participants d'une conversation (destinataires des notifications de nouveau message). */
    @Transactional(readOnly = true)
    public List<UUID> otherParticipants(UUID conversationId, UUID senderId) {
        return participants.findByConversationId(conversationId).stream()
                .map(ConversationParticipant::getUserId).filter(u -> !u.equals(senderId)).toList();
    }

    @Transactional(readOnly = true)
    public UUID bookingOfConversation(UUID conversationId) {
        return conversations.findById(conversationId).map(Conversation::getBookingId).orElse(null);
    }

    @Transactional(readOnly = true)
    public UUID campaignOfConversation(UUID conversationId) {
        return conversations.findById(conversationId).map(Conversation::getUgcCampaignId).orElse(null);
    }

    /** Début du message (pour la notification de nouveau message). */
    @Transactional(readOnly = true)
    public String preview(UUID messageId) {
        return messages.findById(messageId)
                .map(m -> m.getContent() == null || m.getContent().isBlank() ? "[fichier]"
                        : m.getContent().length() > 120 ? m.getContent().substring(0, 120) + "…" : m.getContent())
                .orElse("");
    }

    private void requireParticipant(UUID userId, UUID conversationId) {
        if (!isParticipant(userId, conversationId)) {
            throw new ResourceNotFoundException("conversation", conversationId);
        }
    }

    private static String keyPrefix(UUID conversationId, UUID userId) {
        return "conversations/" + conversationId + "/" + userId + "/";
    }

    private void broadcastAfterCommit(UUID conversationId, ChatEventView event) {
        Runnable send = () -> relay.broadcast(TOPIC_PREFIX + conversationId, event);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /** Statut d'analyse des pièces jointes d'une liste de messages, en une seule requête. */
    private Map<String, FileScanStatus> scansOf(Collection<Message> list) {
        return fileService.statuses(list.stream().map(Message::getStorageKey).filter(Objects::nonNull).toList());
    }

    private MessageView toView(Message m, Map<UUID, String> nameCache, Map<String, FileScanStatus> scans) {
        String name = m.getSenderId() == null ? "YouGC" : nameCache.computeIfAbsent(m.getSenderId(), this::nameOf);
        if (m.isHidden()) {
            return new MessageView(m.getId(), m.getConversationId(), m.getSenderId(), name, m.getMessageType(), null, null,
                    m.getCreatedAt(), null, true);
        }
        FileScanStatus scan = m.getStorageKey() == null ? null : scans.get(m.getStorageKey());
        // message de fichier ancien (avant l'antivirus) : conserve son lien d'origine
        String url = m.getStorageKey() == null ? m.getFileUrl() : fileService.downloadUrl(m.getStorageKey(), scan);
        return new MessageView(m.getId(), m.getConversationId(), m.getSenderId(), name, m.getMessageType(),
                m.getContent(), url, m.getCreatedAt(), scan, false);
    }

    private String nameOf(UUID userId) {
        return brands.findByUserId(userId).map(Brand::getCompanyName)
                .or(() -> creators.findByUserId(userId).map(Creator::getDisplayName))
                .orElse("User");
    }
}
