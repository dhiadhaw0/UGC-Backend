package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.service.NotificationService;
import com.yougc.support.AbstractDeliveryTest;
import com.yougc.support.RecordingEmailSender;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Notifications in-app, préférences par canal, langue, appareils push, e-mails après commit. */
class NotificationControllerIT extends AbstractDeliveryTest {

    @Autowired
    private RecordingEmailSender mails;

    @Autowired
    private NotificationService notifications;

    /** Les comptes de fixtures ont un e-mail factice dans le jeton : on lit le vrai en base. */
    private String emailOf(Account account) {
        return jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, account.userId());
    }

    @Test
    void notificationsAreListedCountedAndMarkedRead() throws Exception {
        Scenario s = escrowedScenario();
        uploadAndSubmit(s.videographer, s.bookingId);

        JsonNode page = body(getJson("/api/v1/notifications?unreadOnly=true", s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(page.get("content").size()).isPositive();
        JsonNode review = null;
        for (JsonNode n : page.get("content")) {
            if (n.get("type").asText().equals("DELIVERABLE_TO_REVIEW")) {
                review = n;
            }
        }
        assertThat(review).isNotNull();
        assertThat(review.get("data").get("bookingId").asText()).isEqualTo(s.bookingId);
        assertThat(review.hasNonNull("readAt")).isFalse();

        long unread = body(getJson("/api/v1/notifications/unread-count", s.brand.accessToken())).get("unread").asLong();
        assertThat(unread).isEqualTo(page.get("content").size());

        postJson("/api/v1/notifications/" + review.get("id").asText() + "/read", s.brand.accessToken(), null).andExpect(status().isNoContent());
        assertThat(body(getJson("/api/v1/notifications/unread-count", s.brand.accessToken())).get("unread").asLong()).isEqualTo(unread - 1);

        // les notifications d'un autre utilisateur restent invisibles
        postJson("/api/v1/notifications/" + review.get("id").asText() + "/read", s.videographer.accessToken(), null).andExpect(status().isNotFound());

        postJson("/api/v1/notifications/read-all", s.brand.accessToken(), null).andExpect(status().isOk());
        assertThat(body(getJson("/api/v1/notifications/unread-count", s.brand.accessToken())).get("unread").asLong()).isZero();
        getJson("/api/v1/notifications?unreadOnly=true", s.brand.accessToken()).andExpect(jsonPath("$.content.length()").value(0));
        getJson("/api/v1/notifications", null).andExpect(status().isUnauthorized());
    }

@Test
    void emailsCarryAnHtmlVersionWithTheTextVersionUnchanged() throws Exception {
        Scenario s = scenario();
        var mail = mails.sentTo(emailOf(s.videographer)).stream().filter(m -> m.subject().equals("Nouvelle offre")).findFirst().orElseThrow();
        assertThat(mail.body()).doesNotContain("<"); // le texte brut reste du texte
        assertThat(mail.html()).contains("<!DOCTYPE html>").contains("dir=\"ltr\"").contains("Nouvelle offre").contains("/notifications\"");
    }

    @Test
    void authenticationEmailsGetAButtonAndKeepTheirTokenInThePlainText() throws Exception {
        Account brand = registerBrand("Html Mail");
        var first = mails.sentTo(emailOf(brand)).get(0);
        assertThat(first.html()).contains("href=\"").contains("verify-email?token=");
        assertThat(mails.lastToken(emailOf(brand))).isPresent(); // le jeton se lit toujours dans le texte brut
    }

    @Test
    void invitationsReachCreatorsInTheirLanguageAndByEmail() throws Exception {
        Scenario s = scenario(); // le booking est créé : les deux créateurs sont invités
        List<String> types = notificationTypes(s.videographer);
        assertThat(countOf(types, "BOOKING_INVITATION")).isEqualTo(1);
        JsonNode first = body(getJson("/api/v1/notifications", s.videographer.accessToken())).get("content").get(0);
        assertThat(first.get("title").asText()).isEqualTo("Nouvelle offre"); // français par défaut
        assertThat(mails.sentTo(emailOf(s.videographer)).stream().anyMatch(m -> m.subject().equals("Nouvelle offre"))).isTrue();

        putJson("/api/v1/notifications/preferences", s.audio.accessToken(), Map.of("locale", "en")).andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("en"));
        notifications.notify(s.audio.userId(), com.yougc.enums.NotificationType.BOOKING_INVITATION, "", Map.of());
        JsonNode latest = body(getJson("/api/v1/notifications", s.audio.accessToken())).get("content").get(0);
        assertThat(latest.get("title").asText()).isEqualTo("New offer");
        putJson("/api/v1/notifications/preferences", s.audio.accessToken(), Map.of("locale", "de")).andExpect(status().isBadRequest());

        putJson("/api/v1/notifications/preferences", s.audio.accessToken(), Map.of("locale", "ar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("ar"));
        notifications.notify(s.audio.userId(), com.yougc.enums.NotificationType.BOOKING_INVITATION, "", Map.of());
        JsonNode arabic = body(getJson("/api/v1/notifications", s.audio.accessToken())).get("content").get(0);
        assertThat(arabic.get("title").asText()).isEqualTo("عرض جديد");
    }

    @Test
    void preferencesSwitchChannelsOffPerType() throws Exception {
        Scenario s = scenario();
        Account creator = s.videographer;
        long before = countOf(notificationTypes(creator), "BOOKING_CONFIRMED");

        putJson("/api/v1/notifications/preferences", creator.accessToken(), Map.of("items", List.of(
                Map.of("channel", "IN_APP", "type", "BOOKING_CONFIRMED", "enabled", false),
                Map.of("channel", "EMAIL", "type", "BOOKING_CONFIRMED", "enabled", false)))).andExpect(status().isOk());
        JsonNode prefs = body(getJson("/api/v1/notifications/preferences", creator.accessToken()).andExpect(status().isOk()));
        assertThat(prefs.get("items").toString()).contains("BOOKING_CONFIRMED");

        mails.clear();
        payAndEscrow(s); // confirme le booking : BOOKING_CONFIRMED pour tout le monde
        assertThat(countOf(notificationTypes(creator), "BOOKING_CONFIRMED")).isEqualTo(before); // désactivé pour ce créateur
        assertThat(mails.sentTo(emailOf(creator)).stream().noneMatch(m -> m.subject().equals("Réservation confirmée"))).isTrue();
        assertThat(mails.sentTo(emailOf(s.audio)).stream().anyMatch(m -> m.subject().equals("Réservation confirmée"))).isTrue();
        assertThat(countOf(notificationTypes(s.audio), "BOOKING_CONFIRMED")).isEqualTo(1); // l'autre créateur la reçoit
        assertThat(countOf(notificationTypes(s.brand), "BOOKING_CONFIRMED")).isEqualTo(1);

        putJson("/api/v1/notifications/preferences", creator.accessToken(), Map.of("items", List.of(
                Map.of("channel", "SMS", "type", "BOOKING_CONFIRMED", "enabled", false)))).andExpect(status().isBadRequest());
    }

    @Test
    void devicesAreRegisteredOnceAndMovedToTheLatestUser() throws Exception {
        Account first = registerCreator("Device One", "PHOTOGRAPHER");
        Account second = registerCreator("Device Two", "PHOTOGRAPHER");
        String token = "fcm-" + UUID.randomUUID();

        postJson("/api/v1/devices", first.accessToken(), Map.of("token", token, "platform", "ANDROID")).andExpect(status().isNoContent());
        postJson("/api/v1/devices", first.accessToken(), Map.of("token", token, "platform", "ANDROID")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM device_tokens WHERE token = ?", Integer.class, token)).isEqualTo(1);

        // le même appareil se reconnecte avec un autre compte : le jeton lui est rattaché
        postJson("/api/v1/devices", second.accessToken(), Map.of("token", token, "platform", "IOS")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT user_id FROM device_tokens WHERE token = ?", UUID.class, token)).isEqualTo(second.userId());

        postJson("/api/v1/devices", second.accessToken(), Map.of("token", "", "platform", "IOS")).andExpect(status().isBadRequest());
        postJson("/api/v1/devices", second.accessToken(), Map.of("token", "x", "platform", "PALM")).andExpect(status().isBadRequest());
    }
}
