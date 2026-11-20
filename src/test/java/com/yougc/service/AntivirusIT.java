package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import com.yougc.support.FakeClamd;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Antivirus (spec sections 8 et 11) : un fichier n'est téléchargeable et validable (donc payable) qu'une fois analysé et
 * sain ; un fichier infecté est supprimé du stockage et son propriétaire prévenu. Le démon est un faux clamd qui parle le
 * vrai protocole INSTREAM : toute la chaîne (job, client, stockage, API) est exercée.
 */
@TestPropertySource(properties = "yougc.antivirus.enabled=true")
class AntivirusIT extends AbstractUgcTest {

    private static final FakeClamd CLAMD;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    static {
        try {
            CLAMD = new FakeClamd();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void clamd(DynamicPropertyRegistry registry) {
        registry.add("yougc.antivirus.host", () -> "localhost");
        registry.add("yougc.antivirus.port", CLAMD::port);
    }

    @AfterAll
    static void closeClamd() throws IOException {
        CLAMD.close();
    }

    @Autowired
    private FileService fileService;
    @Autowired
    private StorageService storage;

    @BeforeEach
    void clamdUp() throws IOException {
        CLAMD.mode(FakeClamd.Mode.NORMAL);
        try {
            CLAMD.start();
        } catch (IOException alreadyRunning) {
            // déjà démarré
        }
        jdbc.update("DELETE FROM files WHERE scan_status = 'PENDING'"); // fichiers laissés par un test précédent
    }

    private JsonNode firstFileOf(Scenario s, String creatorUserLabel) throws Exception {
        JsonNode files = deliveries(s.brand, s.bookingId).get(0).get("files");
        assertThat(files).as("fichiers livrés (%s)", creatorUserLabel).isNotEmpty();
        return files.get(0);
    }

    private String eicarKey(Account creator, String bookingId) throws Exception {
        return uploadBytesVia("/api/v1/bookings/" + bookingId + "/uploads/presign", creator, "image/png",
                FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1));
    }

    // ------------------------------------------------------------------ livraisons de booking

    @Test
    void aDeliveryCannotBeApprovedUntilItsFilesAreScannedThenTheFileBecomesDownloadable() throws Exception {
        Scenario s = escrowedScenario();
        String key = upload(s.videographer, s.bookingId, "image/png", 2048);
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());
        String deliveryId = deliveryIdOf(s, s.videographerId);

        JsonNode pending = firstFileOf(s, "avant analyse");
        assertThat(pending.get("scanStatus").asText()).isEqualTo("PENDING");
        assertThat(pending.hasNonNull("fileUrl")).as("aucune URL tant que le fichier n'est pas sain").isFalse();
        approve(s.brand, deliveryId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_NOT_SCANNED"));

        assertThat(fileService.scanPending()).isEqualTo(1);

        JsonNode clean = firstFileOf(s, "après analyse");
        assertThat(clean.get("scanStatus").asText()).isEqualTo("CLEAN");
        HttpResponse<byte[]> download = HTTP.send(HttpRequest.newBuilder(URI.create(clean.get("fileUrl").asText())).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).hasSize(2048);
        approve(s.brand, deliveryId).andExpect(status().isOk());
    }

    @Test
    void anInfectedFileIsDeletedBlocksApprovalAndWarnsTheCreator() throws Exception {
        Scenario s = escrowedScenario();
        String key = eicarKey(s.videographer, s.bookingId);
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());
        String deliveryId = deliveryIdOf(s, s.videographerId);
        assertThat(storage.head(key)).isPresent();

        fileService.scanPending();

        assertThat(storage.head(key)).as("l'objet infecté est supprimé du stockage").isEmpty();
        assertThat(jdbc.queryForObject("SELECT scan_status || ':' || scan_signature FROM files WHERE storage_key = ?", String.class, key))
                .isEqualTo("INFECTED:Eicar-Test-Signature");
        JsonNode file = firstFileOf(s, "infecté");
        assertThat(file.get("scanStatus").asText()).isEqualTo("INFECTED");
        assertThat(file.hasNonNull("fileUrl")).isFalse();
        approve(s.brand, deliveryId).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FILE_INFECTED"));
        assertThat(notificationTypes(s.videographer)).contains("FILE_REJECTED");
        // la marque peut toujours demander une révision : le créateur renvoie une version saine
        requestRevision(s.brand, deliveryId, "Fichier infecté, merci d'en envoyer un autre").andExpect(status().isOk());
        assertThat(deliveryStatus(deliveryId)).isEqualTo("REVISION_REQUESTED");
    }

    @Test
    void theAutomaticApprovalWaitsForTheScan() throws Exception {
        Scenario s = escrowedScenario();
        String key = upload(s.videographer, s.bookingId, "image/png", 2048);
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());
        String deliveryId = deliveryIdOf(s, s.videographerId);

        clock.advance(java.time.Duration.ofDays(8)); // au-delà de auto_approve_days
        autoApprove.autoApproveDue();
        assertThat(deliveryStatus(deliveryId)).as("pas d'approbation automatique d'un fichier non analysé").isEqualTo("UNDER_REVIEW");

        fileService.scanPending();
        autoApprove.autoApproveDue();
        assertThat(deliveryStatus(deliveryId)).isEqualTo("APPROVED");
    }

    @Autowired
    private DeliveryService autoApprove;

    // ------------------------------------------------------------------ panne du démon

    @Test
    void aStoppedDaemonLeavesFilesPendingWithoutCountingAFailureThenTheyAreScanned() throws Exception {
        Scenario s = escrowedScenario();
        String key = upload(s.videographer, s.bookingId, "image/png", 2048);
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());

        CLAMD.stop();
        assertThat(fileService.scanPending()).isZero();
        assertThat(jdbc.queryForObject("SELECT scan_status || ':' || scan_attempts FROM files WHERE storage_key = ?", String.class, key))
                .isEqualTo("PENDING:0");

        CLAMD.start();
        assertThat(fileService.scanPending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT scan_status FROM files WHERE storage_key = ?", String.class, key)).isEqualTo("CLEAN");
    }

    @Test
    void repeatedEngineErrorsEndInErrorAnAdminCanListAndRescan() throws Exception {
        Scenario s = escrowedScenario();
        String key = upload(s.videographer, s.bookingId, "image/png", 2048);
        submit(s.videographer, s.bookingId, List.of(file(key, "FINAL"))).andExpect(status().isCreated());
        CLAMD.mode(FakeClamd.Mode.ERROR_ANSWER);

        for (int i = 0; i < 5; i++) {
            fileService.scanPending();
        }
        assertThat(jdbc.queryForObject("SELECT scan_status || ':' || scan_attempts FROM files WHERE storage_key = ?", String.class, key))
                .isEqualTo("ERROR:5");
        approve(s.brand, deliveryIdOf(s, s.videographerId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_NOT_SCANNED"));

        Account admin = adminAccount();
        JsonNode errors = body(getJson("/api/v1/admin/files?status=ERROR", admin.accessToken()).andExpect(status().isOk()));
        assertThat(errors.get("content")).hasSize(1);
        assertThat(errors.get("content").get(0).get("storageKey").asText()).isEqualTo(key);
        String fileId = errors.get("content").get(0).get("id").asText();

        CLAMD.mode(FakeClamd.Mode.NORMAL);
        postJson("/api/v1/admin/files/" + fileId + "/rescan", admin.accessToken(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.scanStatus").value("PENDING"));
        fileService.scanPending();
        assertThat(jdbc.queryForObject("SELECT scan_status FROM files WHERE id = ?::uuid", String.class, fileId)).isEqualTo("CLEAN");
        // une relance n'est possible que depuis ERROR
        postJson("/api/v1/admin/files/" + fileId + "/rescan", admin.accessToken(), null).andExpect(status().isConflict());
        // réservé aux administrateurs
        getJson("/api/v1/admin/files", s.brand.accessToken()).andExpect(status().isForbidden());
        postJson("/api/v1/admin/files/" + fileId + "/rescan", s.videographer.accessToken(), null).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ portfolio

    @Test
    void anInfectedPortfolioItemDisappearsFromTheProfile() throws Exception {
        Account creator = registerCreator("Portfolio infecté", "PHOTOGRAPHER");
        String clean = uploadBytesVia("/api/v1/creators/me/portfolio/presign", creator, "image/png", new byte[1024]);
        String infected = uploadBytesVia("/api/v1/creators/me/portfolio/presign", creator, "image/png",
                FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1));
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", clean, "title", "Sain")).andExpect(status().isCreated());
        postJson("/api/v1/creators/me/portfolio", creator.accessToken(), Map.of("storageKey", infected, "title", "Infecté")).andExpect(status().isCreated());
        getJson("/api/v1/creators/me", creator.accessToken()).andExpect(jsonPath("$.portfolio.length()").value(2));

        fileService.scanPending();

        getJson("/api/v1/creators/me", creator.accessToken()).andExpect(jsonPath("$.portfolio.length()").value(1))
                .andExpect(jsonPath("$.portfolio[0].title").value("Sain"));
        assertThat(notificationTypes(creator)).contains("FILE_REJECTED");
    }

    // ------------------------------------------------------------------ pièces jointes du chat

    @Test
    void aChatAttachmentHasNoLinkUntilScannedThenSubscribersAreUpdated() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = body(getJson("/api/v1/conversations", s.brand.accessToken()).andExpect(status().isOk())).get(0).get("id").asText();
        String key = uploadBytesVia("/api/v1/conversations/" + conv + "/uploads/presign", s.brand, "application/pdf", new byte[2048]);

        JsonNode sent = body(postJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken(),
                Map.of("messageType", "FILE", "content", "Le brief", "storageKey", key)).andExpect(status().isCreated()));
        assertThat(sent.get("scanStatus").asText()).isEqualTo("PENDING");
        assertThat(sent.hasNonNull("fileUrl")).isFalse();

        fileService.scanPending();

        JsonNode scanned = body(getJson("/api/v1/conversations/" + conv + "/messages", s.videographer.accessToken()).andExpect(status().isOk()))
                .get("content").get(0);
        assertThat(scanned.get("scanStatus").asText()).isEqualTo("CLEAN");
        assertThat(HTTP.send(HttpRequest.newBuilder(URI.create(scanned.get("fileUrl").asText())).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).statusCode()).isEqualTo(200);
    }

    @Test
    void anInfectedChatAttachmentIsDeletedAndNeverServed() throws Exception {
        Scenario s = scenario();
        acceptAllAndConfirm(s);
        String conv = body(getJson("/api/v1/conversations", s.brand.accessToken()).andExpect(status().isOk())).get(0).get("id").asText();
        String key = uploadBytesVia("/api/v1/conversations/" + conv + "/uploads/presign", s.videographer, "application/pdf",
                FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1));
        postJson("/api/v1/conversations/" + conv + "/messages", s.videographer.accessToken(),
                Map.of("messageType", "FILE", "storageKey", key)).andExpect(status().isCreated());

        fileService.scanPending();

        JsonNode message = body(getJson("/api/v1/conversations/" + conv + "/messages", s.brand.accessToken()).andExpect(status().isOk()))
                .get("content").get(0);
        assertThat(message.get("scanStatus").asText()).isEqualTo("INFECTED");
        assertThat(message.hasNonNull("fileUrl")).isFalse();
        assertThat(storage.head(key)).isEmpty();
        assertThat(notificationTypes(s.videographer)).contains("FILE_REJECTED");
    }

    // ------------------------------------------------------------------ campagnes UGC

    @Test
    void aCampaignContentIsPaidOnlyOnceItsFileIsClean() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String contentId = deliver(p, "FINAL");

        JsonNode pending = body(getJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/deliverables", f.brand().accessToken())
                .andExpect(status().isOk())).get(0);
        assertThat(pending.get("scanStatus").asText()).isEqualTo("PENDING");
        assertThat(pending.hasNonNull("fileUrl")).isFalse();
        approveContent(f.brand(), contentId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_NOT_SCANNED"));
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("ACCEPTED");

        fileService.scanPending();

        approveContent(f.brand(), contentId).andExpect(status().isOk());
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("PAID");
    }

    @Test
    void anInfectedCampaignContentCannotBeApprovedButCanBeRevised() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        String key = uploadBytesVia("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/uploads/presign", p.account(), "image/png",
                FakeClamd.EICAR.getBytes(StandardCharsets.ISO_8859_1));
        String contentId = body(submitContent(p, "FINAL", key).andExpect(status().isCreated())).get("id").asText();

        fileService.scanPending();

        approveContent(f.brand(), contentId).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FILE_INFECTED"));
        reviseContent(f.brand(), contentId, "Fichier infecté").andExpect(status().isOk());
        assertThat(notificationTypes(p.account())).contains("FILE_REJECTED");
    }
}
