package com.yougc.controller;

import com.yougc.dto.NotificationDtos.NotificationView;
import com.yougc.dto.NotificationDtos.PreferencesUpdate;
import com.yougc.dto.NotificationDtos.PreferencesView;
import com.yougc.dto.NotificationDtos.RegisterDeviceRequest;
import com.yougc.dto.NotificationDtos.UnreadCountView;
import com.yougc.dto.PageResponse;
import com.yougc.security.CurrentUser;
import com.yougc.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "notification")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/notifications")
    @Operation(summary = "Mes notifications in-app, les plus récentes d'abord (unreadOnly=true pour les non lues)")
    public PageResponse<NotificationView> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                               @ParameterObject Pageable pageable) {
        return notifications.list(CurrentUser.id(), unreadOnly, pageable);
    }

    @GetMapping("/notifications/unread-count")
    @Operation(summary = "Nombre de notifications non lues")
    public UnreadCountView unreadCount() {
        return new UnreadCountView(notifications.unreadCount(CurrentUser.id()));
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Marque une notification comme lue")
    public void markRead(@PathVariable UUID id) {
        notifications.markRead(CurrentUser.id(), id);
    }

    @PostMapping("/notifications/read-all")
    @Operation(summary = "Marque toutes mes notifications comme lues")
    public UnreadCountView markAllRead() {
        notifications.markAllRead(CurrentUser.id());
        return new UnreadCountView(0);
    }

    @GetMapping("/notifications/preferences")
    @Operation(summary = "Langue et préférences par canal (IN_APP, EMAIL, PUSH) et type de notification")
    public PreferencesView preferences() {
        return notifications.preferences(CurrentUser.id());
    }

    @PutMapping("/notifications/preferences")
    @Operation(summary = "Met à jour la langue (fr / en) et/ou les préférences par canal et type")
    public PreferencesView updatePreferences(@Valid @RequestBody PreferencesUpdate update) {
        return notifications.updatePreferences(CurrentUser.id(), update);
    }

    @PostMapping("/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Enregistre le jeton push (FCM) de l'appareil courant")
    public void registerDevice(@Valid @RequestBody RegisterDeviceRequest request) {
        notifications.registerDevice(CurrentUser.id(), request.token(), request.platform());
    }
}
