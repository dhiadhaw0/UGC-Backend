package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Upload direct vers MinIO par URL pré-signée (aucun fichier ne passe par le backend). */
class PortfolioServiceIT extends AbstractApiTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private JsonNode presign(Account creator, String contentType, long size) throws Exception {
        return body(postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", contentType, "sizeBytes", size)).andExpect(status().isOk()));
    }

    private int upload(JsonNode presigned, String contentType, byte[] data) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(presigned.get("uploadUrl").asText()))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(data));
        presigned.get("headers").fields().forEachRemaining(e -> {
            if (!e.getKey().equalsIgnoreCase("content-type")) {
                req.header(e.getKey(), e.getValue().asText());
            }
        });
        req.header("Content-Type", contentType);
        return HTTP.send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** Presign + upload réel + renvoie la clé de stockage. */
    private String uploadImage(Account creator, int size) throws Exception {
        byte[] data = new byte[size];
        JsonNode presigned = presign(creator, "image/png", size);
        assertThat(upload(presigned, "image/png", data)).isEqualTo(200);
        return presigned.get("storageKey").asText();
    }

    @Test
    void fullPortfolioFlowPresignUploadRegisterListDelete() throws Exception {
        Account creator = registerCreator("Portfolio Pro", "PHOTOGRAPHER");
        UUID creatorId = creatorIdOf(creator);

        JsonNode presigned = presign(creator, "image/png", 2048);
        assertThat(presigned.get("method").asText()).isEqualTo("PUT");
        assertThat(presigned.get("storageKey").asText()).startsWith("creators/" + creatorId + "/portfolio/").endsWith(".png");
        assertThat(upload(presigned, "image/png", new byte[2048])).isEqualTo(200);

        JsonNode item = body(postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of(
                "storageKey", presigned.get("storageKey").asText(), "title", "Campagne été",
                "description", "Série plage")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaType").value("IMAGE"))
                .andExpect(jsonPath("$.title").value("Campagne été"))
                .andExpect(jsonPath("$.position").value(0)));
        assertThat(item.get("mediaUrl").asText()).contains(presigned.get("storageKey").asText());
        // le fichier est réellement accessible dans le stockage
        assertThat(item.get("mediaUrl").asText()).startsWith("http");

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(jsonPath("$.portfolio.length()").value(1))
                .andExpect(jsonPath("$.portfolio[0].id").value(item.get("id").asText()));

        deleteJson("/api/v1/creators/me/portfolio/" + item.get("id").asText(), creator.accessToken())
                .andExpect(status().isNoContent());
        getJson("/api/v1/creators/me", creator.accessToken()).andExpect(jsonPath("$.portfolio.length()").value(0));
        deleteJson("/api/v1/creators/me/portfolio/" + item.get("id").asText(), creator.accessToken())
                .andExpect(status().isNotFound());
    }

    @Test
    void portfolioItemsKeepTheirOrderAndPositionDefaultsToTheEnd() throws Exception {
        Account creator = registerCreator("Order Test", "PHOTOGRAPHER");
        String k1 = uploadImage(creator, 100);
        String k2 = uploadImage(creator, 100);
        String k3 = uploadImage(creator, 100);

        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", k1, "title", "one"))
                .andExpect(jsonPath("$.position").value(0));
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", k2, "title", "two"))
                .andExpect(jsonPath("$.position").value(1));
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(),
                Map.of("storageKey", k3, "title", "zero", "position", 0)).andExpect(status().isCreated());

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(jsonPath("$.portfolio.length()").value(3))
                .andExpect(jsonPath("$.portfolio[2].title").value("two"));
    }

    @Test
    void registeringWithoutUploadingIsRejected() throws Exception {
        Account creator = registerCreator("No Upload", "PHOTOGRAPHER");
        JsonNode presigned = presign(creator, "image/jpeg", 100);

        postJson("/api/v1/creators/me/portfolio", creator.accessToken(),
                Map.of("storageKey", presigned.get("storageKey").asText()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));
    }

    @Test
    void aFileCannotBeRegisteredTwice() throws Exception {
        Account creator = registerCreator("Twice", "PHOTOGRAPHER");
        String key = uploadImage(creator, 100);
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", key))
                .andExpect(status().isCreated());

        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", key))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PORTFOLIO_ITEM_EXISTS"));
    }

    @Test
    void aCreatorCannotRegisterAnotherCreatorsFile() throws Exception {
        Account owner = registerCreator("Owner", "PHOTOGRAPHER");
        Account thief = registerCreator("Thief", "PHOTOGRAPHER");
        String ownerKey = uploadImage(owner, 100);

        postJson("/api/v1/creators/me/portfolio", thief.accessToken(), Map.of("storageKey", ownerKey))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FOREIGN_STORAGE_KEY"));
        postJson("/api/v1/creators/me/portfolio", thief.accessToken(),
                Map.of("storageKey", "creators/" + creatorIdOf(thief) + "/portfolio/../../other/file.png"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aCreatorCannotDeleteAnotherCreatorsPortfolioItem() throws Exception {
        Account owner = registerCreator("Owner", "PHOTOGRAPHER");
        Account other = registerCreator("Other", "PHOTOGRAPHER");
        String key = uploadImage(owner, 100);
        String itemId = body(postJson("/api/v1/creators/me/portfolio", owner.accessToken(), Map.of("storageKey", key))
                .andExpect(status().isCreated())).get("id").asText();

        deleteJson("/api/v1/creators/me/portfolio/" + itemId, other.accessToken()).andExpect(status().isNotFound());

        getJson("/api/v1/creators/me", owner.accessToken()).andExpect(jsonPath("$.portfolio.length()").value(1));
    }

    @Test
    void uploadsWithTheWrongSizeOrTypeAreRejectedByTheStorage() throws Exception {
        Account creator = registerCreator("Tamper", "PHOTOGRAPHER");
        JsonNode presigned = presign(creator, "image/png", 100);

        // taille différente de celle signée
        assertThat(upload(presigned, "image/png", new byte[500])).isGreaterThanOrEqualTo(400);
        // type MIME différent de celui signé
        assertThat(upload(presigned, "video/mp4", new byte[100])).isGreaterThanOrEqualTo(400);
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(),
                Map.of("storageKey", presigned.get("storageKey").asText())).andExpect(status().isBadRequest());
    }

    @Test
    void presignRejectsUnsupportedTypesAndOversizedFiles() throws Exception {
        Account creator = registerCreator("Limits", "PHOTOGRAPHER");

        postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", "application/x-msdownload", "sizeBytes", 100))
                .andExpect(status().isUnsupportedMediaType());
        postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", "text/html", "sizeBytes", 100)).andExpect(status().isUnsupportedMediaType());
        postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 16L * 1024 * 1024))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
        postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 0)).andExpect(status().isBadRequest());
        // une vidéo peut être plus lourde qu'une image
        postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                Map.of("contentType", "video/mp4", "sizeBytes", 100L * 1024 * 1024)).andExpect(status().isOk());
    }

    @Test
    void portfolioSizeIsCappedByThePlatformSetting() throws Exception {
        Account creator = registerCreator("Cap", "PHOTOGRAPHER");
        settings.update(PlatformSettingsService.Keys.PORTFOLIO_MAX_ITEMS, "1", null);
        try {
            String k1 = uploadImage(creator, 100);
            postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", k1))
                    .andExpect(status().isCreated());

            postJson("/api/v1/creators/me/portfolio/presign", creator.accessToken(),
                    Map.of("contentType", "image/png", "sizeBytes", 100))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("PORTFOLIO_FULL"));
        } finally {
            settings.update(PlatformSettingsService.Keys.PORTFOLIO_MAX_ITEMS, "30", null);
        }
    }

    @Test
    void brandsCannotUsePortfolioEndpoints() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/creators/me/portfolio/presign", brand.accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isForbidden());
        postJson("/api/v1/creators/me/portfolio", null, Map.of("storageKey", "x")).andExpect(status().isUnauthorized());
    }

    @org.springframework.beans.factory.annotation.Autowired
    PlatformSettingsService settings;
}
