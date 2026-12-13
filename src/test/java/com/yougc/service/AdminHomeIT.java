package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.dto.AdminHomeDtos.AdminHomeCheck;
import com.yougc.dto.AdminHomeDtos.AdminHomeReconciliation;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Accueil de l'administrateur par rôle : chaque rôle ne reçoit que ses blocs ; alertes, rapprochement interne, délais du
 * support et courbes. La base est partagée entre les tests : on compare des <b>écarts</b> (avant / après) ou on borne le
 * contrôle à un paiement ou un créateur.
 */
class AdminHomeIT extends AbstractPaymentTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AdminHomeService home;

    @Autowired
    EscrowService escrow;

    private Account root;

    private Account root() throws Exception {
        if (root == null) {
            root = adminAccount();
        }
        return root;
    }

    private Account staff(String role) throws Exception {
        String email = uniqueEmail("home");
        postJson("/api/v1/admin/admins", root().accessToken(),
                Map.of("email", email, "password", PASSWORD, "firstName", "Staff", "role", role))
                .andExpect(status().isCreated());
        return login(email, PASSWORD);
    }

    private JsonNode home(Account who) throws Exception {
        return body(getJson("/api/v1/admin/home", who.accessToken()).andExpect(status().isOk()));
    }

    private static AdminHomeCheck check(AdminHomeReconciliation r, String code) {
        return r.checks().stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------- rôles

    @Test
    void everyRoleReceivesOnlyItsOwnBlocksAndTheGrowthCurves() throws Exception {
        record Expected(String role, String block) {
        }
        for (Expected e : new Expected[] {new Expected("SUPER", "alerts"), new Expected("FINANCE", "finance"),
                new Expected("MODERATION", "moderation"), new Expected("SUPPORT", "support")}) {
            Account who = e.role().equals("SUPER") ? root() : staff(e.role());
            JsonNode h = home(who);

            assertThat(h.get("role").asText()).isEqualTo(e.role());
            for (String block : new String[] {"alerts", "finance", "moderation", "support"}) {
                assertThat(h.has(block)).as(e.role() + " / " + block).isEqualTo(block.equals(e.block()));
            }
            assertThat(h.get("growth").get("signups")).as("30 jours, aujourd'hui compris").hasSize(AdminHomeService.WINDOW_DAYS);
            assertThat(h.get("growth").get("topBrands").size()).isLessThanOrEqualTo(AdminHomeService.TOP_SIZE);
            assertThat(h.get("growth").get("topCreators").size()).isLessThanOrEqualTo(AdminHomeService.TOP_SIZE);
        }
    }

    @Test
    void onlyAdministratorsOpenTheHome() throws Exception {
        getJson("/api/v1/admin/home", registerBrand("Atlas").accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/home", registerCreator("Lina", "VIDEOGRAPHER").accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/home", null).andExpect(status().isUnauthorized());
    }

    @Test
    void theRankingsExposeNoContactDetailsAndAreSortedByActivity() throws Exception {
        JsonNode growth = home(root()).get("growth");

        for (String list : new String[] {"topBrands", "topCreators"}) {
            long previous = Long.MAX_VALUE;
            for (JsonNode row : growth.get(list)) {
                assertThat(row.has("email")).isFalse();
                long n = row.get(list.equals("topBrands") ? "payments" : "releasedShares").asLong();
                assertThat(n).isLessThanOrEqualTo(previous);
                previous = n;
            }
        }
    }

    // ------------------------------------------------------------------ alertes

    @Test
    void alertsCountPendingWithdrawalsOldDisputesAndFilesInError() throws Exception {
        Scenario s = scenario();
        JsonNode before = home(root()).get("alerts");

        // litige ouvert depuis 3 jours (compté) et un autre tout frais, sur une autre réservation (pas compté)
        UUID owner = s.brand.userId();
        insertDispute(UUID.fromString(s.bookingId), owner, Instant.now().minus(3, ChronoUnit.DAYS));
        Scenario fresh = scenario();
        insertDispute(UUID.fromString(fresh.bookingId), fresh.brand.userId(), Instant.now());
        // fichier en erreur d'analyse
        jdbc.update("INSERT INTO files (owner_id, storage_key, mime_type, size_bytes, purpose, scan_status) VALUES (?, ?, 'image/png', 10, 'PORTFOLIO', 'ERROR')",
                owner, "test/" + UUID.randomUUID());

        JsonNode after = home(root()).get("alerts");
        assertThat(after.get("disputesOver48h").asLong() - before.get("disputesOver48h").asLong()).isEqualTo(1);
        assertThat(after.get("filesScanError").asLong() - before.get("filesScanError").asLong()).isEqualTo(1);
        assertThat(after.get("ledgerUnbalanced").asLong()).as("grand livre intact").isZero();
    }

    private void insertDispute(UUID bookingId, UUID openedBy, Instant createdAt) {
        jdbc.update("INSERT INTO disputes (booking_id, opened_by, reason, status, created_at) VALUES (?, ?, 'Test', 'OPEN', ?)",
                bookingId, openedBy, Timestamp.from(createdAt));
    }

    // ------------------------------------------------------------ rapprochement

    @Test
    void theReconciliationStaysConsistentAcrossPaymentReleaseAndRefund() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        assertThat(home.reconciliation(paymentId, null).consistent()).as("séquestre").isTrue();

        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        assertThat(home.reconciliation(paymentId, null).consistent()).as("une part libérée").isTrue();

        body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + s.bookingId + "/refund")
                        .header("Idempotency-Key", "refund-" + UUID.randomUUID()),
                root().accessToken(), Map.of("reason", "Litige")).andExpect(status().isOk()));
        AdminHomeReconciliation after = home.reconciliation(paymentId, null);
        assertThat(after.consistent()).as("après remboursement : " + after).isTrue();
        assertThat(after.checks()).extracting(AdminHomeCheck::code)
                .containsExactly("LEDGER_BALANCED", "ESCROW_MATCHES_SPLITS", "WITHDRAWALS_HELD");
    }

    @Test
    void aPartThatLeavesEscrowWithoutTheLedgerIsReportedPerCurrencyAndNeverSummed() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);
        UUID paymentId = paymentIdOf(s.bookingId);
        escrow.release(UUID.fromString(s.bookingId), s.videographerId);
        UUID released = jdbc.queryForObject("SELECT id FROM payment_splits WHERE payment_id = ? AND status = 'RELEASED'", UUID.class, paymentId);
        BigDecimal amount = jdbc.queryForObject("SELECT amount FROM payment_splits WHERE id = ?", BigDecimal.class, released);

        // on « oublie » qu'une part est libérée : l'écart doit apparaître, dans sa devise
        jdbc.update("UPDATE payment_splits SET status = 'PENDING' WHERE id = ?", released);
        try {
            AdminHomeCheck gap = check(home.reconciliation(paymentId, null), "ESCROW_MATCHES_SPLITS");
            assertThat(gap.ok()).isFalse();
            assertThat(gap.differences()).hasSize(1);
            assertThat(gap.differences().get(0).currency()).isEqualTo("EUR");
            assertThat(gap.differences().get(0).amount()).isEqualByComparingTo(amount.negate());
        } finally {
            jdbc.update("UPDATE payment_splits SET status = 'RELEASED' WHERE id = ?", released);
        }
        assertThat(home.reconciliation(paymentId, null).consistent()).isTrue();
    }

    @Test
    void aWithdrawalThatNeverHeldTheWalletIsReported() throws Exception {
        Account creator = registerCreator("Retrait", "VIDEOGRAPHER");
        UUID creatorId = creatorIdOf(creator);
        UUID withdrawal = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO withdrawal_requests (id, creator_id, amount, currency, holder_name, account_encrypted, account_last4)
                VALUES (?, ?, 10, 'EUR', 'Test', 'x', '1234')""", withdrawal, creatorId);
        try {
            AdminHomeCheck c = check(home.reconciliation(null, creatorId), "WITHDRAWALS_HELD");
            assertThat(c.ok()).isFalse();
            assertThat(c.count()).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM withdrawal_requests WHERE id = ?", withdrawal);
        }
        assertThat(check(home.reconciliation(null, creatorId), "WITHDRAWALS_HELD").ok()).isTrue();
    }

    @Test
    void theFinanceBlockCarriesEscrowWithdrawalsDocumentsAndTheReconciliation() throws Exception {
        Scenario s = scenario();
        payAndEscrow(s);

        JsonNode finance = home(staff("FINANCE")).get("finance");

        assertThat(finance.get("escrow")).isNotEmpty();
        assertThat(finance.get("escrow").get(0).get("currency").asText()).isEqualTo("EUR");
        assertThat(finance.get("documentsThisMonth").has("withholdingCertificates")).isTrue();
        assertThat(finance.get("reconciliation").get("checks")).hasSize(3);
        assertThat(finance.has("refundsLast30Days")).isTrue();
    }

    // ---------------------------------------------------------------- support

    @Test
    void supportCountsWaitingTicketsAndAveragesTheFirstResponse() throws Exception {
        Account support = staff("SUPPORT");
        Account brand = registerBrand("Support Home");
        JsonNode before = home(support).get("support");

        Map<String, Object> ticket = new LinkedHashMap<>();
        ticket.put("category", "GENERAL");
        ticket.put("subject", "Question");
        ticket.put("body", "Bonjour");
        JsonNode opened = body(postJson("/api/v1/support/tickets", brand.accessToken(), ticket).andExpect(status().isCreated()));
        String id = opened.get("ticket").get("id").asText();

        JsonNode waiting = home(support).get("support");
        assertThat(waiting.get("ticketsAwaitingReply").asLong() - before.get("ticketsAwaitingReply").asLong()).isEqualTo(1);

        // la première réponse de l'équipe arrive 5 h après l'ouverture
        jdbc.update("UPDATE support_tickets SET created_at = now() - interval '5 hours' WHERE id = ?::uuid", id);
        jdbc.update("UPDATE support_messages SET created_at = now() - interval '5 hours' WHERE ticket_id = ?::uuid", id);
        postJson("/api/v1/support/tickets/" + id + "/messages", support.accessToken(), Map.of("body", "Nous regardons.")).andExpect(status().isOk());

        JsonNode answered = home(support).get("support");
        assertThat(answered.get("ticketsAwaitingReply").asLong()).isEqualTo(waiting.get("ticketsAwaitingReply").asLong() - 1);
        assertThat(answered.get("firstResponseSamples").asLong()).isGreaterThan(before.get("firstResponseSamples").asLong());
        assertThat(answered.get("averageFirstResponseHours").asDouble()).isPositive();
    }

    // ------------------------------------------------------------- modération

    @Test
    void moderationCountsPendingCreatorsAndRecentSuspensions() throws Exception {
        Account moderator = staff("MODERATION");
        JsonNode before = home(moderator).get("moderation");

        registerCreator("En attente", "VIDEOGRAPHER");
        Account brand = registerBrand("À suspendre");
        postJson("/api/v1/admin/users/" + brand.userId() + "/suspend", root().accessToken(), Map.of("reason", "Test"))
                .andExpect(status().isOk());

        JsonNode after = home(moderator).get("moderation");
        assertThat(after.get("creatorsPending").asLong() - before.get("creatorsPending").asLong()).isEqualTo(1);
        assertThat(after.get("usersSuspendedLast7Days").asLong() - before.get("usersSuspendedLast7Days").asLong()).isEqualTo(1);
    }

    // ----------------------------------------------------------------- courbes

    @Test
    void todaysSignupsAndPaymentsLandOnTheCurves() throws Exception {
        JsonNode before = home(root()).get("growth");
        Scenario s = scenario();
        payAndEscrow(s);
        JsonNode after = home(root()).get("growth");

        JsonNode b = before.get("signups").get(AdminHomeService.WINDOW_DAYS - 1);
        JsonNode a = after.get("signups").get(AdminHomeService.WINDOW_DAYS - 1);
        assertThat(a.get("brands").asLong()).isGreaterThan(b.get("brands").asLong());
        assertThat(a.get("creators").asLong()).isGreaterThan(b.get("creators").asLong());

        long countBefore = lastDayCount(before, "EUR");
        assertThat(lastDayCount(after, "EUR")).isEqualTo(countBefore + 1);
        for (JsonNode series : after.get("paymentVolume")) {
            assertThat(series.get("days")).hasSize(AdminHomeService.WINDOW_DAYS);
        }
    }

    private static long lastDayCount(JsonNode growth, String currency) {
        for (JsonNode series : growth.get("paymentVolume")) {
            if (series.get("currency").asText().equals(currency)) {
                return series.get("days").get(AdminHomeService.WINDOW_DAYS - 1).get("count").asLong();
            }
        }
        return 0;
    }
}
