package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Aides pour les scénarios de livraison : envoi réel dans MinIO par URL pré-signée, soumission, revue, notifications. */
public abstract class AbstractDeliveryTest extends AbstractPaymentTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** Booking confirmé et payé (séquestre de 800 €) : les deux livraisons sont PENDING. */
    protected Scenario escrowedScenario() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        return s;
    }

    /** Presign + envoi réel du fichier dans le stockage ; renvoie la clé de stockage. */
    protected String upload(Account creator, String bookingId, String contentType, int size) throws Exception {
        return uploadVia("/api/v1/bookings/" + bookingId + "/uploads/presign", creator, contentType, size);
    }

    /** Idem pour n'importe quelle route de pré-signature. */
    protected String uploadVia(String presignPath, Account creator, String contentType, int size) throws Exception {
        return uploadBytesVia(presignPath, creator, contentType, new byte[size]);
    }

    /** Envoie un contenu précis (par exemple la chaîne de test EICAR pour l'antivirus). */
    protected String uploadBytesVia(String presignPath, Account creator, String contentType, byte[] content) throws Exception {
        JsonNode presigned = body(postJson(presignPath, creator.accessToken(),
                Map.of("contentType", contentType, "sizeBytes", content.length)).andExpect(status().isOk()));
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(presigned.get("uploadUrl").asText()))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content));
        presigned.get("headers").fields().forEachRemaining(e -> {
            if (!e.getKey().equalsIgnoreCase("content-type")) {
                req.header(e.getKey(), e.getValue().asText());
            }
        });
        req.header("Content-Type", contentType);
        assertThat(HTTP.send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
        return presigned.get("storageKey").asText();
    }

    protected static Map<String, String> file(String storageKey, String type) {
        return Map.of("storageKey", storageKey, "fileType", type);
    }

    protected ResultActions submit(Account creator, String bookingId, List<Map<String, String>> files) throws Exception {
        return postJson("/api/v1/bookings/" + bookingId + "/deliveries", creator.accessToken(), Map.of("files", files));
    }

    /** Envoie un fichier FINAL puis soumet la livraison. */
    protected JsonNode uploadAndSubmit(Account creator, String bookingId) throws Exception {
        String key = upload(creator, bookingId, "image/png", 2048);
        return body(submit(creator, bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated()));
    }

    protected JsonNode deliveries(Account who, String bookingId) throws Exception {
        return body(getJson("/api/v1/bookings/" + bookingId + "/deliveries", who.accessToken()).andExpect(status().isOk()));
    }

    /** Identifiant de la livraison d'un créateur (lue côté marque). */
    protected String deliveryIdOf(Scenario s, UUID creatorId) throws Exception {
        for (JsonNode d : deliveries(s.brand, s.bookingId)) {
            if (d.get("creatorId").asText().equals(creatorId.toString())) {
                return d.get("id").asText();
            }
        }
        throw new IllegalStateException("no delivery for creator " + creatorId);
    }

    protected ResultActions approve(Account brand, String deliveryId) throws Exception {
        return postJson("/api/v1/deliveries/" + deliveryId + "/approve", brand.accessToken(), null);
    }

    protected ResultActions requestRevision(Account brand, String deliveryId, String comment) throws Exception {
        return postJson("/api/v1/deliveries/" + deliveryId + "/request-revision", brand.accessToken(), Map.of("comment", comment));
    }

    protected String bookingStatus(String bookingId) {
        return jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, UUID.fromString(bookingId));
    }

    protected String deliveryStatus(String deliveryId) {
        return jdbc.queryForObject("SELECT status FROM deliveries WHERE id = ?", String.class, UUID.fromString(deliveryId));
    }

    // ------------------------------------------------------------------ notifications

    protected List<String> notificationTypes(Account who) throws Exception {
        JsonNode page = body(getJson("/api/v1/notifications?size=100", who.accessToken()).andExpect(status().isOk()));
        List<String> types = new ArrayList<>();
        page.get("content").forEach(n -> types.add(n.get("type").asText()));
        return types;
    }

    protected long countOf(List<String> types, String type) {
        return types.stream().filter(type::equals).count();
    }

    protected JsonNode adminResolve(Account admin, String disputeId, String decision, Integer brandSharePercent) throws Exception {
        Map<String, Object> request = brandSharePercent == null
                ? Map.of("decision", decision, "resolution", "Décision de l'administration")
                : Map.of("decision", decision, "resolution", "Décision de l'administration", "brandSharePercent", brandSharePercent);
        return body(postJson("/api/v1/admin/disputes/" + disputeId + "/resolve", admin.accessToken(), request).andExpect(status().isOk()));
    }

    protected String openDispute(Account who, String bookingId) throws Exception {
        return body(postJson("/api/v1/bookings/" + bookingId + "/disputes", who.accessToken(), Map.of("reason", "Le livrable ne correspond pas au brief"))
                .andExpect(status().isCreated())).get("id").asText();
    }
}
