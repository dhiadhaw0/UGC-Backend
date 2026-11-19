package com.yougc.service;

import com.yougc.dto.ChatDtos.ChatEventView;
import com.yougc.dto.ChatDtos.ConversationView;
import com.yougc.dto.ChatDtos.MessageView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Booking;
import com.yougc.entity.Brand;
import com.yougc.entity.Conversation;
import com.yougc.entity.ConversationParticipant;
import com.yougc.entity.Creator;
import com.yougc.entity.Message;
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
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Messagerie (M09) : une conversation de groupe par booking, ouverte à la confirmation. Seuls les participants
 * (la marque et les créateurs ayant accepté) lisent et écrivent ; une conversation d'autrui est introuvable (404).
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
    private final SimpMessagingTemplate broker;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ChatService(ConversationRepository conversations, ConversationParticipantRepository participants,
                       MessageRepository messages, BookingRepository bookings, BookingMemberRepository bookingMembers,
                       BrandRepository brands, CreatorRepository creators, SimpMessagingTemplate broker,
                       ApplicationEventPublisher events, Clock clock) {
        this.conversations = conversations;
        this.participants = participants;
        this.messages = messages;
        this.bookings = bookings;
        this.bookingMembers = bookingMembers;
        this.brands = brands;
        this.creators = creators;
        this.broker = broker;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ ouverture (BookingConfirmedEvent)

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
                .filter(java.util.Objects::nonNull)
                .forEach(userIds::add);
        Instant now = clock.instant();
        participants.saveAll(userIds.stream().map(u -> new ConversationParticipant(conversation.getId(), u, now)).toList());
        messages.save(new Message(conversation.getId(), null,
                "Réservation confirmée : la conversation est ouverte. / Booking confirmed: the conversation is open.",
                MessageType.SYSTEM, null));
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<ConversationView> myConversations(UUID userId) {
        Map<UUID, String> names = new HashMap<>();
        return conversations.findOfParticipant(userId).stream().map(c -> {
            ConversationParticipant me = participants.findByConversationIdAndUserId(c.getId(), userId).orElseThrow();
            Instant since = me.getLastReadAt() != null ? me.getLastReadAt() : Instant.EPOCH;
            MessageView last = messages.findFirstByConversationIdOrderByCreatedAtDescIdDesc(c.getId())
                    .map(m -> toView(m, names)).orElse(null);
            return new ConversationView(c.getId(), c.getBookingId(), last,
                    messages.countUnread(c.getId(), userId, since), c.getCreatedAt());
        }).toList();
    }

    /** Historique paginé, du plus récent au plus ancien. */
    @Transactional(readOnly = true)
    public PageResponse<MessageView> messages(UUID userId, UUID conversationId, Pageable pageable) {
        requireParticipant(userId, conversationId);
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Map<UUID, String> names = new HashMap<>();
        return PageResponse.from(messages.findByConversationId(conversationId, sorted), m -> toView(m, names));
    }

    // ------------------------------------------------------------------ écriture

    /** Utilisé par REST et WebSocket : persiste, puis diffuse APRÈS validation de la transaction. */
    @Transactional
    public MessageView send(UUID userId, UUID conversationId, MessageType type, String content, String fileUrl) {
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
        if (type == MessageType.FILE && (fileUrl == null || fileUrl.isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "fileUrl is required for a FILE message");
        }
        Message saved = messages.saveAndFlush(new Message(conversationId, userId, content, type, fileUrl));
        MessageView view = toView(saved, new HashMap<>());
        events.publishEvent(new ChatMessageSentEvent(conversationId, saved.getId(), userId));
        broadcastAfterCommit(conversationId,
                new ChatEventView(ChatEventView.Type.MESSAGE, conversationId, view, userId, saved.getCreatedAt()));
        return view;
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

    private void broadcastAfterCommit(UUID conversationId, ChatEventView event) {
        Runnable send = () -> broker.convertAndSend(TOPIC_PREFIX + conversationId, event);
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

    private MessageView toView(Message m, Map<UUID, String> nameCache) {
        String name = m.getSenderId() == null ? "YouGC" : nameCache.computeIfAbsent(m.getSenderId(), this::nameOf);
        return new MessageView(m.getId(), m.getConversationId(), m.getSenderId(), name, m.getMessageType(),
                m.getContent(), m.getFileUrl(), m.getCreatedAt());
    }

    private String nameOf(UUID userId) {
        return brands.findByUserId(userId).map(Brand::getCompanyName)
                .or(() -> creators.findByUserId(userId).map(Creator::getDisplayName))
                .orElse("User");
    }
}
