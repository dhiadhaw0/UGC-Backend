package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.exception.ApiException;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mode agence : membres, parts de revenus, pourcentages figés à la réservation, et versement séparé de chaque membre à la
 * libération (commission de la plateforme calculée sur la part de chacun, 15 % dans les tests).
 */
class AgencyIT extends AbstractPaymentTest {

    @Autowired
    EscrowService escrow;

    private UUID ownerId;
    private UUID anaId;
    private UUID benId;
    private Account owner;
    private Account ana;
    private Account ben;

    private void people() {
        ownerId = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 300, 4.5);
        anaId = testData.verified("EDITOR", "STANDARD", "Paris", 200, 4.5);
        benId = testData.verified("AUDIO", "STANDARD", "Paris", 200, 4.5);
        owner = accountOfCreator(ownerId);
        ana = accountOfCreator(anaId);
        ben = accountOfCreator(benId);
    }

    private JsonNode createAgency() throws Exception {
        return body(postJson("/api/v1/agencies", owner.accessToken(), Map.of("name", "Studio Lune", "description", "Vidéo et son"))
                .andExpect(status().isCreated()));
    }

    private void join(Account member, UUID memberId) throws Exception {
        postJson("/api/v1/agencies/me/members", owner.accessToken(), Map.of("creatorId", memberId)).andExpect(status().isOk());
        JsonNode invites = body(getJson("/api/v1/creators/me/agency-invitations", member.accessToken()).andExpect(status().isOk()));
        assertThat(invites).hasSize(1);
        postJson("/api/v1/agency-invitations/" + invites.get(0).get("id").asText() + "/accept", member.accessToken(), null)
                .andExpect(status().isOk());
    }

    private JsonNode setShares(int ownerBps, int anaBps, int benBps) throws Exception {
        return body(putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", ownerBps),
                Map.of("creatorId", anaId, "shareBps", anaBps),
                Map.of("creatorId", benId, "shareBps", benBps)))).andExpect(status().isOk()));
    }

    /** Agence à trois : propriétaire 50 %, Ana 30 %, Ben 20 %. */
    private void threeMemberAgency() throws Exception {
        people();
        createAgency();
        join(ana, anaId);
        join(ben, benId);
        setShares(5_000, 3_000, 2_000);
    }

    /** La marque embauche le propriétaire à 400 € (mission), paie, et le paiement est en séquestre. */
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

    // ------------------------------------------------------------------ agence et parts

    @Test
    void anOwnerBuildsAnAgencyAndSharesItsRevenue() throws Exception {
        people();
        JsonNode created = createAgency();
        assertThat(created.get("ownedByMe").asBoolean()).isTrue();
        assertThat(created.get("myShareBps").asInt()).isEqualTo(10_000);
        join(ana, anaId);
        join(ben, benId);

        JsonNode mine = body(getJson("/api/v1/agencies/me", ana.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("ownedByMe").asBoolean()).isFalse();
        assertThat(mine.get("myShareBps").asInt()).isZero(); // un nouveau membre démarre à 0 %

        JsonNode shared = setShares(5_000, 3_000, 2_000);
        assertThat(shared.get("members")).extracting(m -> m.get("shareBps").asInt()).containsExactlyInAnyOrder(5_000, 3_000, 2_000);

        putJson("/api/v1/agencies/me", owner.accessToken(), Map.of("name", "Studio Lune", "accountManagerCreatorId", anaId.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountManagerCreatorId").value(anaId.toString()));
        getJson("/api/v1/creators/" + ownerId + "/agency", ben.accessToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Studio Lune")).andExpect(jsonPath("$.members.length()").value(2))
                .andExpect(jsonPath("$.members[0].shareBps").doesNotExist());
    }

    @Test
    void sharesMustCoverTheActiveMembersAndAddUpToOneHundredPercent() throws Exception {
        people();
        createAgency();
        join(ana, anaId);

        putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", 6_000), Map.of("creatorId", anaId, "shareBps", 3_000))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AGENCY_SHARES_INVALID"));
        putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", 10_000))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AGENCY_SHARES_INVALID"));
        putJson("/api/v1/agencies/me/shares", ana.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", anaId, "shareBps", 10_000)))).andExpect(status().isNotFound()); // pas propriétaire
    }

    @Test
    void aMemberWithoutAPayoutAccountCannotGetAShare() throws Exception {
        people();
        createAgency();
        join(ana, anaId);
        testData.setPayouts(anaId, false);

        putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", 5_000), Map.of("creatorId", anaId, "shareBps", 5_000))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AGENCY_MEMBER_NOT_PAYABLE"));
    }

    @Test
    void leavingGivesTheShareBackToTheOwnerAndTheOwnerCannotLeave() throws Exception {
        threeMemberAgency();

        postJson("/api/v1/agencies/me/leave", ben.accessToken(), null).andExpect(status().isNoContent());
        JsonNode view = body(getJson("/api/v1/agencies/me", owner.accessToken()).andExpect(status().isOk()));
        assertThat(view.get("members")).hasSize(2);
        assertThat(view.get("myShareBps").asInt()).isEqualTo(7_000); // 5 000 + les 2 000 de Ben
        getJson("/api/v1/agencies/me", ben.accessToken()).andExpect(status().isNotFound());

        postJson("/api/v1/agencies/me/leave", owner.accessToken(), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AGENCY_OWNER_CANNOT_LEAVE"));
    }

    @Test
    void aCreatorBelongsToOneAgencyAtATime() throws Exception {
        threeMemberAgency();
        Account other = accountOfCreator(testData.verified("MODEL", "STANDARD", "Paris", 100, 4.5));

        postJson("/api/v1/agencies", ana.accessToken(), Map.of("name", "Autre")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_AGENCY"));
        postJson("/api/v1/agencies", other.accessToken(), Map.of("name", "Autre")).andExpect(status().isCreated());
        postJson("/api/v1/agencies/me/members", owner.accessToken(), Map.of("creatorId", anaId)).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ argent

    @Test
    void releasePaysEveryMemberSeparatelyWithTheirOwnCommission() throws Exception {
        threeMemberAgency();
        Account brand = registerBrand("Acme");
        String bookingId = hiredAndPaid(brand);
        UUID paymentId = paymentIdOf(bookingId);

        EscrowService.ReleaseResult result = escrow.release(UUID.fromString(bookingId), ownerId);

        assertThat(result.released()).isTrue();
        assertThat(result.allReleased()).isTrue();
        assertThat(stripeCalls("/v1/transfers")).hasSize(3); // un transfert par membre
        // 400 € : propriétaire 200 (commission 30) · Ana 120 (18) · Ben 80 (12)
        assertThat(result.netAmount()).isEqualByComparingTo("340.00");
        assertThat(result.platformFee()).isEqualByComparingTo("60.00");
        assertThat(ledgerBalance(paymentId, "CREATOR")).isEqualByComparingTo("340");
        assertThat(ledgerBalance(paymentId, "PLATFORM")).isEqualByComparingTo("60");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("0");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
        assertThat(paymentStatus(paymentId)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForList("SELECT gross, platform_fee FROM split_payouts WHERE payment_split_id IN "
                        + "(SELECT id FROM payment_splits WHERE payment_id = ?) ORDER BY gross DESC", paymentId))
                .extracting(r -> ((BigDecimal) r.get("gross")).setScale(2).toPlainString() + "/"
                        + ((BigDecimal) r.get("platform_fee")).setScale(2).toPlainString())
                .containsExactly("200.00/30.00", "120.00/18.00", "80.00/12.00");

        JsonNode payouts = body(getJson("/api/v1/creators/me/agency-payouts", ana.accessToken()).andExpect(status().isOk()));
        assertThat(payouts.get("content")).hasSize(1);
        assertThat(payouts.get("content").get(0).get("gross").decimalValue()).isEqualByComparingTo("120");
        assertThat(payouts.get("content").get(0).get("net").decimalValue()).isEqualByComparingTo("102");
    }

    @Test
    void releasingTwiceDoesNotPayAnyoneTwice() throws Exception {
        threeMemberAgency();
        String bookingId = hiredAndPaid(registerBrand("Acme"));

        escrow.release(UUID.fromString(bookingId), ownerId);
        EscrowService.ReleaseResult again = escrow.release(UUID.fromString(bookingId), ownerId);

        assertThat(again.released()).isFalse();
        assertThat(stripeCalls("/v1/transfers")).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM split_payouts WHERE payment_split_id IN "
                + "(SELECT id FROM payment_splits WHERE payment_id = ?)", Integer.class, paymentIdOf(bookingId))).isEqualTo(3);
    }

    @Test
    void sharesAreFrozenAtBookingTimeWhateverHappensToTheAgencyAfterwards() throws Exception {
        threeMemberAgency();
        String bookingId = hiredAndPaid(registerBrand("Acme"));
        UUID paymentId = paymentIdOf(bookingId);

        // après la réservation : Ben part, les pourcentages changent
        postJson("/api/v1/agencies/me/leave", ben.accessToken(), null).andExpect(status().isNoContent());
        putJson("/api/v1/agencies/me/shares", owner.accessToken(), Map.of("shares", List.of(
                Map.of("creatorId", ownerId, "shareBps", 1_000), Map.of("creatorId", anaId, "shareBps", 9_000))))
                .andExpect(status().isOk());

        escrow.release(UUID.fromString(bookingId), ownerId);

        assertThat(jdbc.queryForObject("SELECT gross FROM split_payouts WHERE creator_id = ?", BigDecimal.class, benId))
                .isEqualByComparingTo("80.00"); // Ben est payé quand même, au pourcentage d'origine
        assertThat(jdbc.queryForObject("SELECT gross FROM split_payouts WHERE creator_id = ?", BigDecimal.class, anaId))
                .isEqualByComparingTo("120.00");
        assertThat(ledgerImbalance(paymentId)).isEqualByComparingTo("0");
    }

    @Test
    void ifOneMemberCannotBePaidNothingLeavesAndTheFundsStayInEscrow() throws Exception {
        threeMemberAgency();
        String bookingId = hiredAndPaid(registerBrand("Acme"));
        UUID paymentId = paymentIdOf(bookingId);
        testData.setPayouts(benId, false);

        assertThatThrownBy(() -> escrow.release(UUID.fromString(bookingId), ownerId))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PAYOUT_ACCOUNT_NOT_READY"));
        assertThat(stripeCalls("/v1/transfers")).isEmpty();
        assertThat(paymentStatus(paymentId)).isEqualTo("ESCROWED");
        assertThat(ledgerBalance(paymentId, "ESCROW")).isEqualByComparingTo("400");

        testData.setPayouts(benId, true);
        assertThat(escrow.release(UUID.fromString(bookingId), ownerId).released()).isTrue();
        assertThat(stripeCalls("/v1/transfers")).hasSize(3);
    }

    @Test
    void anAgencyWithOnlyItsOwnerPaysOneTransferLikeASingleCreator() throws Exception {
        people();
        createAgency();
        String bookingId = hiredAndPaid(registerBrand("Acme"));

        escrow.release(UUID.fromString(bookingId), ownerId);

        assertThat(stripeCalls("/v1/transfers")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM split_payouts WHERE payment_split_id IN "
                + "(SELECT id FROM payment_splits WHERE payment_id = ?)", Integer.class, paymentIdOf(bookingId))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_member_payout_shares WHERE booking_member_id IN "
                + "(SELECT id FROM booking_members WHERE booking_id = ?)", Integer.class, UUID.fromString(bookingId))).isZero();
    }

    @Test
    void bookingAnAgencyWhoseMemberCannotBePaidIsRefusedUpFront() throws Exception {
        threeMemberAgency();
        testData.setPayouts(benId, false);
        Account brand = registerBrand("Acme");
        String jobId = body(postJson("/api/v1/jobs", brand.accessToken(), Map.of("title", "Clip", "description", "Un clip",
                "requiredRole", "VIDEOGRAPHER", "remote", true)).andExpect(status().isCreated())).get("id").asText();
        String applicationId = body(postJson("/api/v1/jobs/" + jobId + "/applications", owner.accessToken(),
                Map.of("price", 400, "deliveryDays", 7, "message", "Avec mon équipe")).andExpect(status().isCreated())).get("id").asText();

        perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + applicationId + "/accept")
                .header("Idempotency-Key", "h-" + UUID.randomUUID()), brand.accessToken(), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREATOR_NOT_PAYABLE"));
    }

    @Test
    void sharedSplitsAreLeftOutOfTheOwnersPersonalEarnings() throws Exception {
        threeMemberAgency();
        hiredAndPaid(registerBrand("Acme"));

        JsonNode earnings = body(getJson("/api/v1/creators/me/earnings", owner.accessToken()).andExpect(status().isOk()));
        assertThat(earnings.get("items").get("content")).isEmpty();
        assertThat(earnings.get("totals")).isEmpty();
    }
}
