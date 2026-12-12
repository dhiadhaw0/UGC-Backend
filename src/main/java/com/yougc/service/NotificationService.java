package com.yougc.service;

import com.yougc.dto.NotificationDtos.NotificationView;
import com.yougc.dto.NotificationDtos.PreferenceItem;
import com.yougc.dto.NotificationDtos.PreferencesUpdate;
import com.yougc.dto.NotificationDtos.PreferencesView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.DeviceToken;
import com.yougc.entity.Notification;
import com.yougc.entity.NotificationPreference;
import com.yougc.enums.DevicePlatform;
import com.yougc.enums.NotificationChannel;
import com.yougc.enums.NotificationType;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.DeviceTokenRepository;
import com.yougc.repository.NotificationPreferenceRepository;
import com.yougc.repository.NotificationRepository;
import com.yougc.util.EmailLayout;
import com.yougc.util.NotificationTemplates;
import com.yougc.util.PageRequests;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Notifications (M15) : in-app (stockées), e-mail et push, selon les préférences de l'utilisateur et sa langue.
 * La ligne in-app est écrite dans la transaction de l'événement d'origine ; l'e-mail et le push partent APRÈS le
 * commit (jamais de message pour une action annulée) et leurs échecs ne remontent pas à l'appelant.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final Set<String> SORTABLE = Set.of("createdAt");

    /** Canaux coupés par défaut pour un type (l'utilisateur peut les réactiver). */
    private static final Map<NotificationType, Set<NotificationChannel>> DEFAULT_OFF = Map.of(
            NotificationType.NEW_MESSAGE, Set.of(NotificationChannel.EMAIL));

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;
    private final DeviceTokenRepository devices;
    private final UserService users;
    private final EmailSender email;
    private final PushSender push;
    private final Clock clock;
    private final String appBaseUrl;

    public NotificationService(NotificationRepository notifications, NotificationPreferenceRepository preferences,
                               DeviceTokenRepository devices, UserService users, EmailSender email, PushSender push,
                               Clock clock, @Value("${yougc.app.base-url:http://localhost:3000}") String appBaseUrl) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.devices = devices;
        this.users = users;
        this.email = email;
        this.push = push;
        this.clock = clock;
        this.appBaseUrl = appBaseUrl;
    }

    // ------------------------------------------------------------------ envoi

    @Transactional
    public void notify(UUID userId, NotificationType type, String detail, Map<String, Object> data) {
        String locale = users.localeOf(userId);
        NotificationTemplates.Rendered text = NotificationTemplates.render(type, locale, detail);
        Map<String, Object> payload = data == null ? Map.of() : data;

        if (enabled(userId, NotificationChannel.IN_APP, type)) {
            notifications.save(new Notification(userId, type.name(), text.title(), text.body(), payload));
        }
        boolean sendEmail = enabled(userId, NotificationChannel.EMAIL, type);
        boolean sendPush = enabled(userId, NotificationChannel.PUSH, type);
        if (sendEmail || sendPush) {
            String address = users.getById(userId).email();
            List<String> tokens = sendPush ? devices.findByUserId(userId).stream().map(DeviceToken::getToken).toList() : List.of();
            afterCommit(() -> {
                if (sendEmail) {
                    safely("e-mail", () -> email.send(address, text.title(), text.body(),
                            EmailLayout.html(locale, text.title(), text.body(), EmailLayout.Cta.OPEN_APP, appBaseUrl + "/notifications")));
                }
                tokens.forEach(t -> safely("push", () -> push.send(t, text.title(), text.body(), payload)));
            });
        }
    }

    /** FCM a déclaré ce jeton invalide ou désinscrit : l'appareil est oublié (un jeton mort ne sera plus jamais réessayé). */
    @org.springframework.context.event.EventListener
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW) // l'envoi se fait APRÈS la validation de la transaction d'origine
    public void onDeviceRejected(com.yougc.event.DeviceEvents.DeviceTokenRejectedEvent event) {
        devices.findByToken(event.token()).ifPresent(devices::delete);
    }

    private boolean enabled(UUID userId, NotificationChannel channel, NotificationType type) {
        return preferences.findByUserIdAndChannelAndType(userId, channel, type.name())
                .map(NotificationPreference::isEnabled)
                .orElseGet(() -> !DEFAULT_OFF.getOrDefault(type, Set.of()).contains(channel));
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private static void safely(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("Could not send {} notification: {}", what, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(UUID userId, boolean unreadOnly, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Notification> page = unreadOnly ? notifications.findUnread(userId, safe) : notifications.findByUserId(userId, safe);
        return PageResponse.from(page, n -> new NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(),
                n.getData(), n.getReadAt(), n.getCreatedAt()));
    }

    @Transactional(readOnly = true)
    public long unreadCount(UUID userId) {
        return notifications.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        notifications.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("notification", notificationId))
                .markRead(clock.instant());
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return notifications.markAllRead(userId, clock.instant());
    }

    // ------------------------------------------------------------------ préférences et appareils

    @Transactional(readOnly = true)
    public PreferencesView preferences(UUID userId) {
        return new PreferencesView(users.localeOf(userId), preferences.findByUserId(userId).stream()
                .map(p -> new PreferenceItem(p.getChannel(), p.getType(), p.isEnabled())).toList());
    }

    @Transactional
    public PreferencesView updatePreferences(UUID userId, PreferencesUpdate update) {
        if (update.locale() != null) {
            users.changeLocale(userId, update.locale());
        }
        if (update.items() != null) {
            for (PreferenceItem item : update.items()) {
                validateType(item.type());
                preferences.findByUserIdAndChannelAndType(userId, item.channel(), item.type())
                        .ifPresentOrElse(p -> p.setEnabled(item.enabled()),
                                () -> preferences.save(new NotificationPreference(userId, item.channel(), item.type(), item.enabled())));
            }
        }
        return preferences(userId);
    }

    private static void validateType(String type) {
        try {
            NotificationType.valueOf(type);
        } catch (IllegalArgumentException e) {
            throw new com.yougc.exception.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Unknown notification type: " + type);
        }
    }

    /** Enregistre (ou réattribue) le jeton d'un appareil : un jeton n'appartient qu'à un seul compte à la fois. */
    @Transactional
    public void registerDevice(UUID userId, String token, DevicePlatform platform) {
        devices.findByToken(token).ifPresentOrElse(
                d -> d.reassign(userId, platform, clock.instant()),
                () -> devices.save(new DeviceToken(userId, token, platform, clock.instant())));
    }
}
