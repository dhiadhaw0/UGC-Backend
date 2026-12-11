package com.yougc.util;

import com.yougc.enums.NotificationType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTemplatesTest {

    @ParameterizedTest
    @EnumSource(NotificationType.class)
    void everyTypeHasATextInEveryLanguage(NotificationType type) {
        assertThat(NotificationTemplates.covers(type)).isTrue();
        assertThat(NotificationTemplates.coversArabic(type)).isTrue();
        NotificationTemplates.Rendered fr = NotificationTemplates.render(type, "fr", "détail");
        NotificationTemplates.Rendered en = NotificationTemplates.render(type, "en", "detail");
        NotificationTemplates.Rendered ar = NotificationTemplates.render(type, "ar", "تفصيل");
        assertThat(fr.title()).isNotBlank();
        assertThat(en.title()).isNotBlank();
        assertThat(ar.title()).isNotBlank();
        assertThat(fr.body()).isNotBlank().doesNotContain("{detail}");
        assertThat(en.body()).isNotBlank().doesNotContain("{detail}");
        assertThat(ar.body()).isNotBlank().doesNotContain("{detail}");
        // le texte arabe est bien de l'arabe, pas une copie du français (sauf le message de chat : simple détail)
        if (type != NotificationType.NEW_MESSAGE) {
            assertThat(ar.title()).isNotEqualTo(fr.title()).isNotEqualTo(en.title());
            assertThat(ar.title().codePoints().anyMatch(c -> c >= 0x0600 && c <= 0x06FF)).isTrue();
        }
    }

    @org.junit.jupiter.api.Test
    void unknownLocalesFallBackToFrenchAndNullDetailIsEmpty() {
        assertThat(NotificationTemplates.render(NotificationType.BOOKING_CANCELLED, "de", null).title()).isEqualTo("Réservation annulée");
        assertThat(NotificationTemplates.render(NotificationType.BOOKING_CANCELLED, "en", null).title()).isEqualTo("Booking cancelled");
        assertThat(NotificationTemplates.render(NotificationType.BOOKING_CANCELLED, "AR", null).title()).isEqualTo("تم إلغاء الحجز");
        assertThat(NotificationTemplates.render(NotificationType.NEW_MESSAGE, "fr", "Salut !").body()).isEqualTo("Salut !");
    }
}
