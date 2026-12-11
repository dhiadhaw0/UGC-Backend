package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractDeliveryTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fichiers de projet versionnés et commentaires horodatés. */
class ProjectFilesIT extends AbstractDeliveryTest {

    private Scenario team() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        return s;
    }

    private String base(Scenario s) {
        return "/api/v1/bookings/" + s.bookingId + "/project/files";
    }

    private String uploadKey(Scenario s, Account who, String contentType) throws Exception {
        return uploadVia(base(s) + "/presign", who, contentType, 4096);
    }

    private JsonNode createFile(Scenario s, Account who, String name, String contentType) throws Exception {
        String key = uploadKey(s, who, contentType);
        return body(postJson(base(s), who.accessToken(), Map.of("name", name, "storageKey", key)).andExpect(status().isCreated()));
    }

    private long notifications(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Long.class, userId, type);
    }

    private JsonNode versionsOf(Scenario s, Account who, String fileId) throws Exception {
        return body(getJson(base(s) + "/" + fileId + "/versions", who.accessToken()).andExpect(status().isOk()));
    }

    private JsonNode comments(Scenario s, Account who, String fileId, String versionId) throws Exception {
        return body(getJson(base(s) + "/" + fileId + "/versions/" + versionId + "/comments", who.accessToken()).andExpect(status().isOk()));
    }

    // ------------------------------------------------------------------ versions

    @Test
    void anyTeamMemberSharesAFileAndEachDepositIsAnImmutableVersion() throws Exception {
        Scenario s = team();
        JsonNode v1 = createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        String fileId = v1.get("id").asText();
        assertThat(v1.get("currentVersion").asInt()).isEqualTo(1);
        assertThat(v1.get("mediaType").asText()).isEqualTo("VIDEO");
        assertThat(v1.get("downloadUrl").asText()).isNotBlank();
        // les autres participants sont prévenus, pas l'auteur
        assertThat(notifications(s.brand.userId(), "PROJECT_FILE_UPLOADED")).isEqualTo(1);
        assertThat(notifications(s.audio.userId(), "PROJECT_FILE_UPLOADED")).isEqualTo(1);
        assertThat(notifications(s.videographer.userId(), "PROJECT_FILE_UPLOADED")).isZero();

        // la marque dépose la v2 après avoir annoté la v1
        String key2 = uploadKey(s, s.brand, "video/mp4");
        postJson(base(s) + "/" + fileId + "/versions", s.brand.accessToken(), Map.of("storageKey", key2, "note", "Version montée"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.versionNumber").value(2))
                .andExpect(jsonPath("$.note").value("Version montée")).andExpect(jsonPath("$.uploadedByRole").value("BRAND"));

        JsonNode list = body(getJson(base(s), s.audio.accessToken()).andExpect(status().isOk()));
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("currentVersion").asInt()).isEqualTo(2);
        assertThat(list.get(0).get("versionCount").asInt()).isEqualTo(2);

        JsonNode versions = versionsOf(s, s.brand, fileId);
        assertThat(versions.get(0).get("versionNumber").asInt()).isEqualTo(2);
        assertThat(versions.get(1).get("versionNumber").asInt()).isEqualTo(1);
        assertThat(versions.get(1).get("uploadedByRole").asText()).isEqualTo("CREATOR");
    }

    @Test
    void uploadRulesAreEnforced() throws Exception {
        Scenario s = team();
        String mine = uploadKey(s, s.videographer, "image/png");
        String theirs = uploadKey(s, s.audio, "image/png");

        // une clé qui n'est pas la mienne, absente du stockage, ou déjà enregistrée
        postJson(base(s), s.videographer.accessToken(), Map.of("name", "A.png", "storageKey", theirs)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FOREIGN_STORAGE_KEY"));
        postJson(base(s), s.videographer.accessToken(), Map.of("name", "A.png", "storageKey",
                mine.substring(0, mine.lastIndexOf('/') + 1) + UUID.randomUUID() + ".png")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));
        postJson(base(s), s.videographer.accessToken(), Map.of("name", "A.png", "storageKey", mine)).andExpect(status().isCreated());
        postJson(base(s), s.videographer.accessToken(), Map.of("name", "B.png", "storageKey", mine)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FILE_ALREADY_SUBMITTED"));
        // un nom est unique dans le projet (casse ignorée) : on ajoute une version
        postJson(base(s), s.audio.accessToken(), Map.of("name", "a.PNG", "storageKey", theirs)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_FILE_NAME_TAKEN"));
        postJson(base(s), s.audio.accessToken(), Map.of("name", " ", "storageKey", theirs)).andExpect(status().isBadRequest());
        // type non autorisé : refusé dès la pré-signature
        postJson(base(s) + "/presign", s.audio.accessToken(), Map.of("contentType", "application/x-msdownload", "sizeBytes", 100))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void onlyParticipantsAccessAndAdminsCanOnlyRead() throws Exception {
        Scenario s = team();
        createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        String outsider = registerCreator("Intruse", "PHOTOGRAPHER").accessToken();

        getJson(base(s), outsider).andExpect(status().isNotFound());
        getJson(base(s), registerBrand("Autre").accessToken()).andExpect(status().isNotFound());
        postJson(base(s) + "/presign", outsider, Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isNotFound());

        String admin = adminAccount().accessToken();
        getJson(base(s), admin).andExpect(status().isOk());
        postJson(base(s) + "/presign", admin, Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isForbidden());
    }

    @Test
    void aFileWhoseScanIsNotCleanHasNoDownloadLink() throws Exception {
        Scenario s = team();
        JsonNode created = createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        jdbc.update("UPDATE files SET scan_status = 'PENDING' WHERE purpose = 'PROJECT' AND owner_id = ?", s.videographer.userId());

        JsonNode list = body(getJson(base(s), s.brand.accessToken()).andExpect(status().isOk()));
        assertThat(list.get(0).get("scanStatus").asText()).isEqualTo("PENDING");
        assertThat(list.get(0).path("downloadUrl").isMissingNode() || list.get(0).get("downloadUrl").isNull()).isTrue();
        JsonNode v = versionsOf(s, s.brand, created.get("id").asText()).get(0);
        assertThat(v.path("downloadUrl").isMissingNode() || v.get("downloadUrl").isNull()).isTrue();
    }

    @Test
    void theBrandOrTheAuthorDeletesAFileAndAClosedBookingFreezesEverything() throws Exception {
        Scenario s = team();
        String id = createFile(s, s.videographer, "Teaser.mp4", "video/mp4").get("id").asText();
        deleteJson(base(s) + "/" + id, s.audio.accessToken()).andExpect(status().isForbidden());
        deleteJson(base(s) + "/" + id, s.videographer.accessToken()).andExpect(status().isNoContent());
        assertThat(body(getJson(base(s), s.brand.accessToken()))).isEmpty();
        getJson(base(s) + "/" + id + "/versions", s.brand.accessToken()).andExpect(status().isNotFound());

        String second = createFile(s, s.audio, "Voix.png", "image/png").get("id").asText();
        deleteJson(base(s) + "/" + second, s.brand.accessToken()).andExpect(status().isNoContent());

        createFile(s, s.audio, "Voix2.png", "image/png");
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", UUID.fromString(s.bookingId));
        assertThat(body(getJson(base(s), s.brand.accessToken()))).hasSize(1);
        postJson(base(s) + "/presign", s.audio.accessToken(), Map.of("contentType", "image/png", "sizeBytes", 100))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
    }

    // ------------------------------------------------------------------ commentaires

    @Test
    void commentsAreOrderedByTimecodeThenDateAndCanBeResolved() throws Exception {
        Scenario s = team();
        JsonNode file = createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        String fileId = file.get("id").asText();
        String versionId = file.get("currentVersionId").asText();
        String url = base(s) + "/" + fileId + "/versions/" + versionId + "/comments";

        postJson(url, s.brand.accessToken(), Map.of("message", "Plus tard", "timecodeMs", 42_000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.timecodeMs").value(42000)).andExpect(jsonPath("$.authorRole").value("BRAND"));
        postJson(url, s.brand.accessToken(), Map.of("message", "Dès le début", "timecodeMs", 1_500)).andExpect(status().isCreated());
        postJson(url, s.audio.accessToken(), Map.of("message", "Remarque générale")).andExpect(status().isCreated());
        postJson(url, s.brand.accessToken(), Map.of("message", " ")).andExpect(status().isBadRequest());
        postJson(url, s.brand.accessToken(), Map.of("message", "Négatif", "timecodeMs", -1)).andExpect(status().isBadRequest());

        JsonNode thread = comments(s, s.videographer, fileId, versionId);
        var order = StreamSupport.stream(thread.spliterator(), false).map(c -> c.get("message").asText()).toList();
        assertThat(order).containsExactly("Dès le début", "Plus tard", "Remarque générale");
        // l'auteur de la version est prévenu des commentaires des autres (2 de la marque, 1 de l'ingénieur son)
        assertThat(notifications(s.videographer.userId(), "FILE_COMMENT")).isEqualTo(3);
        assertThat(notifications(s.brand.userId(), "FILE_COMMENT")).isZero();

        assertThat(body(getJson(base(s), s.brand.accessToken())).get(0).get("openCommentCount").asInt()).isEqualTo(3);
        String first = thread.get(0).get("id").asText();
        postJson(url + "/" + first + "/resolve", s.videographer.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolved").value(true));
        assertThat(body(getJson(base(s), s.brand.accessToken())).get(0).get("openCommentCount").asInt()).isEqualTo(2);
        postJson(url + "/" + first + "/reopen", s.brand.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolved").value(false));
        assertThat(versionsOf(s, s.brand, fileId).get(0).get("commentCount").asInt()).isEqualTo(3);
    }

    @Test
    void aTimecodeOnlyMakesSenseOnAVideoOrASoundAndDeletingACommentIsRestricted() throws Exception {
        Scenario s = team();
        JsonNode image = createFile(s, s.videographer, "Affiche.png", "image/png");
        String url = base(s) + "/" + image.get("id").asText() + "/versions/" + image.get("currentVersionId").asText() + "/comments";

        postJson(url, s.brand.accessToken(), Map.of("message", "Trop sombre", "timecodeMs", 1000)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TIMECODE_NOT_APPLICABLE"));
        String commentId = body(postJson(url, s.audio.accessToken(), Map.of("message", "Trop sombre")).andExpect(status().isCreated())).get("id").asText();

        deleteJson(url + "/" + commentId, s.videographer.accessToken()).andExpect(status().isForbidden());
        deleteJson(url + "/" + commentId, s.brand.accessToken()).andExpect(status().isNoContent());
        assertThat(comments(s, s.brand, image.get("id").asText(), image.get("currentVersionId").asText())).isEmpty();
        getJson(url, registerCreator("Intruse", "PHOTOGRAPHER").accessToken()).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ suppression permise, versions, positions

    @Test
    void theServerSaysWhoMayDeleteFilesVersionsAndComments() throws Exception {
        Scenario s = team();
        JsonNode file = createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        String fileId = file.get("id").asText();
        postJson(base(s) + "/" + fileId + "/versions", s.brand.accessToken(),
                Map.of("storageKey", uploadKey(s, s.brand, "video/mp4"))).andExpect(status().isCreated());

        assertThat(file.get("canDelete").asBoolean()).isTrue();
        assertThat(body(getJson(base(s), s.brand.accessToken())).get(0).get("canDelete").asBoolean()).isTrue();
        assertThat(body(getJson(base(s), s.videographer.accessToken())).get(0).get("canDelete").asBoolean()).isTrue();
        assertThat(body(getJson(base(s), s.audio.accessToken())).get(0).get("canDelete").asBoolean()).isFalse();
        assertThat(body(getJson(base(s), adminAccount().accessToken())).get(0).get("canDelete").asBoolean()).isFalse();

        // v2 déposée par la marque : le vidéaste (auteur du fichier) ne peut supprimer que sa v1
        JsonNode versions = versionsOf(s, s.videographer, fileId);
        assertThat(versions.get(0).get("uploadedByRole").asText()).isEqualTo("BRAND");
        assertThat(versions.get(0).get("canDelete").asBoolean()).isFalse();
        assertThat(versions.get(1).get("canDelete").asBoolean()).isTrue();

        String versionId = versions.get(1).get("id").asText();
        String url = base(s) + "/" + fileId + "/versions/" + versionId + "/comments";
        String commentId = body(postJson(url, s.audio.accessToken(), Map.of("message", "Bien")).andExpect(status().isCreated())).get("id").asText();
        assertThat(comments(s, s.audio, fileId, versionId).get(0).get("canDelete").asBoolean()).isTrue();
        assertThat(comments(s, s.videographer, fileId, versionId).get(0).get("canDelete").asBoolean()).isFalse();
        assertThat(comments(s, s.brand, fileId, versionId).get(0).get("canDelete").asBoolean()).isTrue();
        assertThat(commentId).isNotBlank();
    }

    @Test
    void aVersionCanBeDeletedExceptTheLastOneAndNumbersKeepGrowing() throws Exception {
        Scenario s = team();
        String fileId = createFile(s, s.videographer, "Teaser.mp4", "video/mp4").get("id").asText();
        for (int i = 0; i < 2; i++) {
            postJson(base(s) + "/" + fileId + "/versions", s.videographer.accessToken(),
                    Map.of("storageKey", uploadKey(s, s.videographer, "video/mp4"))).andExpect(status().isCreated());
        }
        JsonNode versions = versionsOf(s, s.brand, fileId);
        assertThat(versions).hasSize(3);
        String v1 = versions.get(2).get("id").asText();
        String v2 = versions.get(1).get("id").asText();
        String v3 = versions.get(0).get("id").asText();

        deleteJson(base(s) + "/" + fileId + "/versions/" + v2, s.audio.accessToken()).andExpect(status().isForbidden());
        deleteJson(base(s) + "/" + fileId + "/versions/" + v2, s.videographer.accessToken()).andExpect(status().isNoContent());
        // la suivante prend le numéro 4 : jamais de doublon avec la v3 restée en place
        postJson(base(s) + "/" + fileId + "/versions", s.videographer.accessToken(),
                Map.of("storageKey", uploadKey(s, s.videographer, "video/mp4"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.versionNumber").value(4));
        assertThat(StreamSupport.stream(versionsOf(s, s.brand, fileId).spliterator(), false).map(v -> v.get("versionNumber").asInt()).toList())
                .containsExactly(4, 3, 1);

        deleteJson(base(s) + "/" + fileId + "/versions/" + v3, s.brand.accessToken()).andExpect(status().isNoContent());
        // la dernière version se garde : on supprime le fichier
        deleteJson(base(s) + "/" + fileId + "/versions/" + versionsOf(s, s.brand, fileId).get(0).get("id").asText(), s.brand.accessToken())
                .andExpect(status().isNoContent());
        deleteJson(base(s) + "/" + fileId + "/versions/" + v1, s.brand.accessToken()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_VERSION"));
        getJson(base(s) + "/" + fileId + "/versions/" + v3 + "/comments", s.brand.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void aCommentCanTargetAPdfPageOrAPointOnAnImageButNeverTwoPositions() throws Exception {
        Scenario s = team();
        JsonNode pdf = createFile(s, s.videographer, "Brief.pdf", "application/pdf");
        JsonNode image = createFile(s, s.videographer, "Affiche.png", "image/png");
        JsonNode video = createFile(s, s.videographer, "Teaser.mp4", "video/mp4");
        String pdfUrl = base(s) + "/" + pdf.get("id").asText() + "/versions/" + pdf.get("currentVersionId").asText() + "/comments";
        String imageUrl = base(s) + "/" + image.get("id").asText() + "/versions/" + image.get("currentVersionId").asText() + "/comments";
        String videoUrl = base(s) + "/" + video.get("id").asText() + "/versions/" + video.get("currentVersionId").asText() + "/comments";

        postJson(pdfUrl, s.brand.accessToken(), Map.of("message", "Page 5", "pageNumber", 5)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.pageNumber").value(5));
        postJson(pdfUrl, s.brand.accessToken(), Map.of("message", "Page 2", "pageNumber", 2)).andExpect(status().isCreated());
        postJson(pdfUrl, s.brand.accessToken(), Map.of("message", "Général")).andExpect(status().isCreated());
        postJson(pdfUrl, s.brand.accessToken(), Map.of("message", "Page 0", "pageNumber", 0)).andExpect(status().isBadRequest());
        var order = StreamSupport.stream(body(getJson(pdfUrl, s.brand.accessToken())).spliterator(), false).map(c -> c.get("message").asText()).toList();
        assertThat(order).containsExactly("Page 2", "Page 5", "Général");

        postJson(imageUrl, s.audio.accessToken(), Map.of("message", "Trop sombre ici", "pinX", 250, "pinY", 700)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.pinX").value(250)).andExpect(jsonPath("$.pinY").value(700));
        postJson(imageUrl, s.audio.accessToken(), Map.of("message", "x", "pinX", 250)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PIN_INCOMPLETE"));
        postJson(imageUrl, s.audio.accessToken(), Map.of("message", "x", "pinX", 1001, "pinY", 10)).andExpect(status().isBadRequest());

        // une position à la fois, et seulement là où elle a un sens
        postJson(videoUrl, s.brand.accessToken(), Map.of("message", "x", "timecodeMs", 1000, "pageNumber", 1)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ONE_POSITION_ONLY"));
        postJson(videoUrl, s.brand.accessToken(), Map.of("message", "x", "pageNumber", 1)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PAGE_NOT_APPLICABLE"));
        postJson(videoUrl, s.brand.accessToken(), Map.of("message", "x", "pinX", 1, "pinY", 1)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PIN_NOT_APPLICABLE"));
        postJson(pdfUrl, s.brand.accessToken(), Map.of("message", "x", "timecodeMs", 1000)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TIMECODE_NOT_APPLICABLE"));
        postJson(imageUrl, s.brand.accessToken(), Map.of("message", "x", "pageNumber", 1)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PAGE_NOT_APPLICABLE"));
    }
}
