package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Portefeuille et pourboires avec une agence : chaque membre est payé selon ses parts figées, dans le mode qu'il a
 * choisi (Stripe ou portefeuille) ; un pourboire au propriétaire est réparti de la même façon.
 */
class WalletAgencyIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    private UUID ownerId;
    private UUID anaId;
    private UUID benId;
    private Account owner;
    private Account ana;
    private Account ben;

    /** Agence à trois : propriétaire 50 %, Ana 30 %, Ben 20 %. */
    private void threeMemberAgency() throws Exception {
        ownerId = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 300, 4.5);
        anaId = testData.verified("EDITOR", "STANDARD", "Paris", 200, 4.5);
        benId = testData.verified("AUDIO", "STANDARD", "Paris", 200, 4.5);
        owner = accountOfCreator(ownerId);
        ana = accountOfCreator(anaId);
        ben = accountOfCreator(benId);
        postJson("/api/v1/agencies", owner.accessToken(), Map.of("name", "Studio Lune", "description", "Vidéo et son")).andExpect(status().isCreated());
        for (Object[] m : new Object[][]{{ana, anaId}, {ben, benId}}) {
            Account member = (Account) m[0];
            postJson("/api/v1/agencies/me/members", owner.accessToken(), Map.of("creatorId", m[1])).andExpect(status().isOk());
            JsonNode invites = body(getJson("/api/v1/creators/me/agency-invitations", member.accessToken()).andExpect(status().isOk()));
            postJson("/api/v1/agency-invitations/" + invites.get(0).get("id").asText() + "/accept", member.accessToken(), null).andExpect(status().isOk());
        }
        putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", 5_000), Map.of("creatorId", anaId, "shareBps", 3_000),
                Map.of("creatorId", benId, "shareBps", 2_000)))).andExpect(status().isOk());
    }

    private String hiredAndPaid(Account brand) throws Exception {
        String jobId = body(postJson("/api/v1/jobs", brand.accessToken(), Map.of("title", "Clip", "description", "Un clip de 30 secondes",
                "requiredRole", "VIDEOGRAPHER", "remote", true)).andExpect(status().isCreated())).get("id").asText();
        String applicationId = body(postJson("/api/v1/jobs/" + jobId + "/applications", owner.accessToken(),
                Map.of("price", 400, "deliveryDays", 7, "message", "Avec mon équipe")).andExpect(status().isCreated())).get("id").asText();
        String bookingId = body(perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + applicationId + "/accept")
                .header("Idempotency-Key", "h-" + UUID.randomUUID()), brand.accessToken(), null).andExpect(status().isOk()))
                .get("bookingId").asText();
        String paymentIntent = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + bookingId + "/pay")
                .header("Idempotency-Key", "p-" + UUID.randomUUID()), brand.accessToken(), null).andExpect(status().isOk()))
                .get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), paymentIntent, 40_000)).andExpect(status().isOk());
        return bookingId;
    }

    private List<String> transferAmounts(UUID paymentId) {
        return stripeCalls("/v1/transfers").stream().map(this::form)
                .filter(f -> paymentId.toString().equals(f.get("metadata[payment_id]"))).map(f -> f.get("amount")).sorted().toList();
    }

    private BigDecimal walletOf(UUID creatorId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM wallet_entries WHERE creator_id = ?", BigDecimal.class, creatorId);
    }

    @Test
    void eachMemberIsPaidInTheModeTheyChose() throws Exception {
        threeMemberAgency();
        jdbc.update("UPDATE creators SET payout_mode = 'WALLET' WHERE id = ?", anaId);
        testData.setPayouts(anaId, false); // Ana n'a pas de compte Stripe prêt : le portefeuille suffit
        String bookingId = hiredAndPaid(registerBrand("Acme"));
        UUID paymentId = paymentIdOf(bookingId);

        escrow.release(UUID.fromString(bookingId), ownerId); // 400 : 200 / 120 / 80 ; commission 15 %

        assertThat(transferAmounts(paymentId)).containsExactly("17000", "6800"); // propriétaire 170 et Ben 68 par Stripe
        assertThat(walletOf(anaId)).isEqualByComparingTo("102.00");               // Ana 120 − 18 dans son portefeuille
        assertThat(walletOf(ownerId)).isEqualByComparingTo("0");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("340.00");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("60.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void aTipToTheOwnerIsSharedLikeTheBooking() throws Exception {
        threeMemberAgency();
        Account brand = registerBrand("Acme");
        String bookingId = hiredAndPaid(brand);
        jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", UUID.fromString(bookingId));

        JsonNode tip = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + bookingId + "/gratuities")
                .header("Idempotency-Key", "tip-agency"), brand.accessToken(),
                Map.of("creatorId", ownerId, "kind", "BONUS", "amount", new BigDecimal("100.00"))).andExpect(status().isOk()));
        webhook(succeeded(newEventId(), tip.get("paymentIntentId").asText(), 10_000)).andExpect(status().isOk());

        UUID paymentId = UUID.fromString(tip.get("paymentId").asText());
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(transferAmounts(paymentId)).containsExactly("2000", "3000", "5000"); // 50 / 30 / 20 %, sans commission
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("100.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM split_payouts p JOIN payment_splits s ON s.id = p.payment_split_id WHERE s.payment_id = ?",
                Integer.class, paymentId)).isEqualTo(3);
    }
}
