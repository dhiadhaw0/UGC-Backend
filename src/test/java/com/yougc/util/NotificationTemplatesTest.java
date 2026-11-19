package com.yougc.util;

import com.yougc.enums.NotificationType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTemplatesTest {

    @ParameterizedTest
    @EnumSource(NotificationType.class)
    void everyTypeHasATextInBothLanguages(NotificationType type) {
        assertThat(NotificationTemplates.covers(type)).isTrue();
        NotificationTemplates.Rendered fr = NotificationTemplates.render(type, "fr", "détail");
        NotificationTemplates.Rendered en = NotificationTemplates.render(type, "en", "detail");
        assertThat(fr.title()).isNotBlank();
        assertThat(en.title()).isNotBlank();
        assertThat(fr.body()).isNotBlank().doesNotContain("{detail}");
        assertThat(en.body()).isNotBlank().doesNotContain("{detail}");
    }

    @org.junit.jupiter.api.Test
    void unknownLocalesFallBackToFrenchAndNullDetailIsEmpty() {
        assertThat(NotificationTemplates.render(NotificationType.BOOKING_CANCELLED, "de", null).title()).isEqualTo("Réservation annulée");
        assertThat(NotificationTemplates.render(NotificationType.BOOKING_CANCELLED, "en", null).title()).isEqualTo("Booking cancelled");
        assertThat(NotificationTemplates.render(NotificationType.NEW_MESSAGE, "fr", "Salut !").body()).isEqualTo("Salut !");
    }
}
