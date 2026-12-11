package com.yougc.dto;

import com.yougc.enums.DevicePlatform;
import com.yougc.enums.NotificationChannel;
import com.yougc.util.SupportedLocales;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationView(UUID id, String type, String title, String body, Map<String, Object> data,
                                   Instant readAt, Instant createdAt) {
    }

    public record PreferenceItem(@NotNull NotificationChannel channel, @NotBlank @Size(max = 50) String type,
                                 @NotNull Boolean enabled) {
    }

    /** PUT /notifications/preferences : langue (fr / en) et/ou préférences par canal et type. */
    public record PreferencesUpdate(@Pattern(regexp = SupportedLocales.PATTERN, message = SupportedLocales.PATTERN_MESSAGE) String locale,
                                    @Size(max = 100) List<@Valid @NotNull PreferenceItem> items) {
    }

    public record PreferencesView(String locale, List<PreferenceItem> items) {
    }

    public record RegisterDeviceRequest(@NotBlank @Size(max = 500) String token, @NotNull DevicePlatform platform) {
    }

    public record UnreadCountView(long unread) {
    }
}
