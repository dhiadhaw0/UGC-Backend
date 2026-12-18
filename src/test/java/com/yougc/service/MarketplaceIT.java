package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractPaymentTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataAccessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Missions et candidatures, services au forfait, devis : chacun aboutit à une réservation directe payable. */
class MarketplaceIT extends AbstractPaymentTest {

    @org.springframework.beans.factory.annotation.Autowired
    private QuoteService quoteService;

    private Account verifiedCreator(String role, double rate) {
        return accountOfCreator(testData.verified(role, "STANDARD", "Paris", rate, 4.5));
    }

    private Account unverifiedCreator() {
        return accountOfCreator(testData.creator("VIDEOGRAPHER", "STANDARD", "Paris", 100, 200, 0, 0, true, false));
    }

    private Map<String, Object> jobBody(String title) {
        return Map.of("title", title, "description", "Une vidéo de 30 secondes pour notre lancement",
                "requiredRole", "VIDEOGRAPHER", "budgetMin", 200, "budgetMax", 500, "remote", true);
    }

    private String createJob(Account brand, String title) throws Exception {
        return body(postJson("/api/v1/jobs", brand.accessToken(), jobBody(title)).andExpect(status().isCreated())).get("id").asText();
    }

    private JsonNode apply(Account creator, String jobId, int price) throws Exception {
        return body(postJson("/api/v1/jobs/" + jobId + "/applications", creator.accessToken(),
                Map.of("price", price, "deliveryDays", 7, "message", "Je peux livrer en une semaine")).andExpect(status().isCreated()));
    }

    private JsonNode hire(Account brand, String applicationId, String key) throws Exception {
        return body(perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + applicationId + "/accept")
                .header("Idempotency-Key", key), brand.accessToken(), null).andExpect(status().isOk()));
    }

    private JsonNode bookingView(Account who, String bookingId) throws Exception {
        return body(getJson("/api/v1/bookings/" + bookingId, who.accessToken()).andExpect(status().isOk()));
    }

    /** Une réservation directe : un seul créateur, déjà accepté, sans brief. */
    private void assertDirectBooking(JsonNode booking, String title, double total, String source) {
        assertThat(booking.path("bookingMode").isMissingNode() || booking.get("bookingMode").isNull()).isTrue();
        assertThat(booking.get("status").asText()).isEqualTo("PENDING");
        assertThat(booking.get("sourceType").asText()).isEqualTo(source);
        assertThat(booking.get("title").asText()).isEqualTo(title);
        assertThat(booking.path("briefId").isMissingNode() || booking.get("briefId").isNull()).isTrue();
        if (total >= 0) { // un créateur ne voit pas le total : on ne le vérifie que côté marque
            assertThat(booking.get("totalCost").decimalValue()).isEqualByComparingTo(String.valueOf(total));
        }
        assertThat(booking.get("members")).hasSize(1);
        assertThat(booking.get("members").get(0).get("inviteStatus").asText()).isEqualTo("ACCEPTED");
    }

    // ------------------------------------------------------------------ missions

    @Test
    void hiringACandidateCreatesADirectBookingAndRejectsTheOthers() throws Exception {
        Account brand = registerBrand("Acme");
        Account chosen = verifiedCreator("VIDEOGRAPHER", 300);
        Account other = verifiedCreator("VIDEOGRAPHER", 320);
        String jobId = createJob(brand, "Vidéo de lancement");
        String chosenApplication = apply(chosen, jobId, 400).get("id").asText();
        String otherApplication = apply(other, jobId, 350).get("id").asText();

        JsonNode list = body(getJson("/api/v1/jobs/" + jobId + "/applications", brand.accessToken()).andExpect(status().isOk()));
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("creator").get("displayName").asText()).isNotBlank();
        getJson("/api/v1/jobs/" + jobId, brand.accessToken()).andExpect(jsonPath("$.applicationCount").value(2));

        JsonNode accepted = hire(brand, chosenApplication, "k-" + UUID.randomUUID());

        assertThat(accepted.get("status").asText()).isEqualTo("ACCEPTED");
        String bookingId = accepted.get("bookingId").asText();
        assertDirectBooking(bookingView(brand, bookingId), "Vidéo de lancement", 400, "JOB");
        assertDirectBooking(bookingView(chosen, bookingId), "Vidéo de lancement", -1, "JOB");
        getJson("/api/v1/jobs/" + jobId, brand.accessToken()).andExpect(jsonPath("$.status").value("FILLED"))
                .andExpect(jsonPath("$.bookingId").value(bookingId));
        JsonNode mine = body(getJson("/api/v1/creators/me/job-applications", other.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("content").get(0).get("status").asText()).isEqualTo("REJECTED");
        assertThat(mine.get("content").get(0).get("id").asText()).isEqualTo(otherApplication);
        getJson("/api/v1/bookings/" + bookingId, other.accessToken()).andExpect(status().isNotFound());
    }

    @Test
    void acceptingTwiceWithTheSameKeyGivesOneBooking() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String application = apply(creator, createJob(brand, "Vidéo"), 400).get("id").asText();
        String key = "k-" + UUID.randomUUID();

        String first = hire(brand, application, key).get("bookingId").asText();
        String second = hire(brand, application, key).get("bookingId").asText();

        assertThat(second).isEqualTo(first);
        postJson("/api/v1/job-applications/" + application + "/accept", brand.accessToken(), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void anAcceptedApplicationCannotBeAcceptedAgainWithANewKey() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String application = apply(creator, createJob(brand, "Vidéo"), 400).get("id").asText();
        hire(brand, application, "k1");

        perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + application + "/accept").header("Idempotency-Key", "k2"),
                brand.accessToken(), null).andExpect(status().isConflict());
    }

    @Test
    void onlyAVerifiedCreatorWithTheRightRoleCanApply() throws Exception {
        Account brand = registerBrand("Acme");
        String jobId = createJob(brand, "Vidéo");

        postJson("/api/v1/jobs/" + jobId + "/applications", unverifiedCreator().accessToken(),
                Map.of("price", 100, "deliveryDays", 3, "message", "Moi"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CREATOR_NOT_VERIFIED"));
        postJson("/api/v1/jobs/" + jobId + "/applications", verifiedCreator("PHOTOGRAPHER", 100).accessToken(),
                Map.of("price", 100, "deliveryDays", 3, "message", "Moi"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ROLE_MISMATCH"));
        postJson("/api/v1/jobs/" + jobId + "/applications", brand.accessToken(),
                Map.of("price", 100, "deliveryDays", 3, "message", "Moi")).andExpect(status().isForbidden());
    }

    @Test
    void aCreatorAppliesOnceButCanWithdrawAndApplyAgain() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String jobId = createJob(brand, "Vidéo");
        String id = apply(creator, jobId, 400).get("id").asText();

        postJson("/api/v1/jobs/" + jobId + "/applications", creator.accessToken(),
                Map.of("price", 300, "deliveryDays", 3, "message", "Encore"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_APPLIED"));
        postJson("/api/v1/job-applications/" + id + "/withdraw", creator.accessToken(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
        JsonNode again = apply(creator, jobId, 350);

        assertThat(again.get("id").asText()).isEqualTo(id);
        assertThat(again.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(again.get("price").decimalValue()).isEqualByComparingTo("350");
    }

    @Test
    void aClosedJobStopsApplicationsButStillAllowsHiringAndIsHiddenFromOthers() throws Exception {
        Account brand = registerBrand("Acme");
        Account early = verifiedCreator("VIDEOGRAPHER", 300);
        Account late = verifiedCreator("VIDEOGRAPHER", 310);
        String jobId = createJob(brand, "Vidéo");
        String application = apply(early, jobId, 400).get("id").asText();

        postJson("/api/v1/jobs/" + jobId + "/close", brand.accessToken(), null).andExpect(jsonPath("$.status").value("CLOSED"));

        postJson("/api/v1/jobs/" + jobId + "/applications", late.accessToken(),
                Map.of("price", 100, "deliveryDays", 3, "message", "Tard")).andExpect(status().isConflict());
        getJson("/api/v1/jobs/" + jobId, late.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/jobs/" + jobId, early.accessToken()).andExpect(status().isOk());
        assertThat(hire(brand, application, "k").get("status").asText()).isEqualTo("ACCEPTED");
    }

    @Test
    void jobsAreSearchableByRoleTextAndBudgetAndOnlyForCreators() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        createJob(brand, "Clip musical unique-xyz");
        body(postJson("/api/v1/jobs", brand.accessToken(), Map.of("title", "Shooting photo", "description", "Produits",
                "requiredRole", "PHOTOGRAPHER", "budgetMax", 100)).andExpect(status().isCreated()));

        JsonNode byText = body(getJson("/api/v1/jobs?q=unique-xyz", creator.accessToken()).andExpect(status().isOk()));
        JsonNode byRole = body(getJson("/api/v1/jobs?role=PHOTOGRAPHER&size=50", creator.accessToken()).andExpect(status().isOk()));
        JsonNode byBudget = body(getJson("/api/v1/jobs?minBudget=300&size=50", creator.accessToken()).andExpect(status().isOk()));

        assertThat(byText.get("content")).hasSize(1);
        assertThat(byText.get("content").get(0).get("brandName").asText()).isEqualTo("Acme");
        assertThat(byText.get("content").get(0).path("applicationCount").isMissingNode()).isTrue(); // réservé à la marque
        assertThat(byRole.get("content")).allMatch(j -> j.get("requiredRole").asText().equals("PHOTOGRAPHER"));
        assertThat(byBudget.get("content")).noneMatch(j -> j.get("title").asText().equals("Shooting photo"));
        getJson("/api/v1/jobs", brand.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/jobs/mine", brand.accessToken()).andExpect(status().isOk());
    }

    @Test
    void anotherBrandCannotSeeOrManageMyJob() throws Exception {
        Account brand = registerBrand("Acme");
        Account intruder = registerBrand("Intruder");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String jobId = createJob(brand, "Vidéo");
        String application = apply(creator, jobId, 400).get("id").asText();

        getJson("/api/v1/jobs/" + jobId, intruder.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/jobs/" + jobId + "/applications", intruder.accessToken()).andExpect(status().isNotFound());
        postJson("/api/v1/jobs/" + jobId + "/close", intruder.accessToken(), null).andExpect(status().isNotFound());
        postJson("/api/v1/job-applications/" + application + "/reject", intruder.accessToken(), null).andExpect(status().isNotFound());
        perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + application + "/accept").header("Idempotency-Key", "x"),
                intruder.accessToken(), null).andExpect(status().isNotFound());
    }

    @Test
    void cancellingAJobRejectsPendingApplications() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String jobId = createJob(brand, "Vidéo");
        apply(creator, jobId, 400);

        postJson("/api/v1/jobs/" + jobId + "/cancel", brand.accessToken(), null).andExpect(jsonPath("$.status").value("CANCELLED"));

        JsonNode mine = body(getJson("/api/v1/creators/me/job-applications", creator.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("content").get(0).get("status").asText()).isEqualTo("REJECTED");
        assertThat(mine.get("content").get(0).get("jobStatus").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void jobValidationRejectsAnInvertedBudget() throws Exception {
        Account brand = registerBrand("Acme");

        postJson("/api/v1/jobs", brand.accessToken(), Map.of("title", "T", "description", "D", "budgetMin", 500, "budgetMax", 100))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aCreatorWithoutPayoutAccountCannotBeHired() throws Exception {
        Account brand = registerBrand("Acme");
        java.util.UUID creatorId = testData.verified("VIDEOGRAPHER", "STANDARD", "Paris", 300, 4.5);
        Account creator = accountOfCreator(creatorId);
        String application = apply(creator, createJob(brand, "Vidéo"), 400).get("id").asText();
        testData.removePayoutAccount(creatorId);

        perform(MockMvcRequestBuilders.post("/api/v1/job-applications/" + application + "/accept").header("Idempotency-Key", "k"),
                brand.accessToken(), null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CREATOR_NOT_PAYABLE"));
        // la requête refusée a tout annulé : aucune réservation n'a été créée
        assertThat(body(getJson("/api/v1/bookings", brand.accessToken()).andExpect(status().isOk())).get("content")).isEmpty();
    }

    @Test
    void aHiredDirectBookingIsPaidIntoEscrowWithTheExistingFlow() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String application = apply(creator, createJob(brand, "Vidéo"), 300).get("id").asText();
        String bookingId = hire(brand, application, "k").get("bookingId").asText();

        String piId = body(perform(MockMvcRequestBuilders.post("/api/v1/bookings/" + bookingId + "/pay")
                .header("Idempotency-Key", "pay-" + UUID.randomUUID()), brand.accessToken(), null).andExpect(status().isOk()))
                .get("paymentIntentId").asText();
        webhook(succeeded(newEventId(), piId, 30_000)).andExpect(status().isOk());

        assertThat(bookingView(brand, bookingId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(payment(brand, bookingId).get("status").asText()).isEqualTo("ESCROWED");
        // le chat de la réservation s'ouvre comme pour toute réservation confirmée
        assertThat(body(getJson("/api/v1/conversations", creator.accessToken()).andExpect(status().isOk())).toString())
                .contains(bookingId);
    }

    // ------------------------------------------------------------------ services au forfait

    private Map<String, Object> gigBody(String title, int basic, int premium) {
        return Map.of("title", title, "description", "Je tourne et monte votre vidéo", "role", "VIDEOGRAPHER",
                "category", "VIDEO_PRODUCTION", "packages", List.of(
                        Map.of("tier", "BASIC", "name", "Essentiel", "description", "1 vidéo de 30 s", "price", basic,
                                "deliveryDays", 7, "revisions", 1),
                        Map.of("tier", "PREMIUM", "name", "Complet", "description", "3 vidéos de 30 s", "price", premium,
                                "deliveryDays", 14, "revisions", 3)));
    }

    private String createGig(Account creator, String title, int basic, int premium) throws Exception {
        return body(postJson("/api/v1/gigs", creator.accessToken(), gigBody(title, basic, premium)).andExpect(status().isCreated()))
                .get("id").asText();
    }

    @Test
    void aGigStaysPrivateUntilPublishedThenIsBrowsableAndOrderable() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        String gigId = createGig(creator, "Vidéo UGC gig-xyz", 150, 400);

        getJson("/api/v1/gigs/" + gigId, brand.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/gigs/" + gigId, creator.accessToken()).andExpect(jsonPath("$.status").value("DRAFT"));
        assertThat(body(getJson("/api/v1/gigs?q=gig-xyz", brand.accessToken()).andExpect(status().isOk())).get("content")).isEmpty();

        postJson("/api/v1/gigs/" + gigId + "/publish", creator.accessToken(), null).andExpect(jsonPath("$.status").value("ACTIVE"));

        JsonNode found = body(getJson("/api/v1/gigs?q=gig-xyz", brand.accessToken()).andExpect(status().isOk())).get("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).get("fromPrice").decimalValue()).isEqualByComparingTo("150");
        assertThat(found.get(0).get("packages")).hasSize(2);
        assertThat(body(getJson("/api/v1/gigs?q=gig-xyz&maxPrice=100", brand.accessToken())).get("content")).isEmpty();
        assertThat(body(getJson("/api/v1/gigs?q=gig-xyz&maxPrice=150", brand.accessToken())).get("content")).hasSize(1);

        String premium = null;
        for (JsonNode p : found.get(0).get("packages")) {
            if (p.get("tier").asText().equals("PREMIUM")) {
                premium = p.get("id").asText();
            }
        }
        JsonNode order = body(perform(MockMvcRequestBuilders.post("/api/v1/gigs/" + gigId + "/orders").header("Idempotency-Key", "o-1"),
                brand.accessToken(), Map.of("packageId", premium, "requirements", "Ton chaleureux")).andExpect(status().isCreated()));

        assertThat(order.get("price").decimalValue()).isEqualByComparingTo("400");
        assertDirectBooking(bookingView(brand, order.get("bookingId").asText()), "Vidéo UGC gig-xyz", 400, "GIG");
        assertDirectBooking(bookingView(creator, order.get("bookingId").asText()), "Vidéo UGC gig-xyz", -1, "GIG");
        getJson("/api/v1/gigs/" + gigId, brand.accessToken()).andExpect(jsonPath("$.ordersCount").value(1));
        // même clé : même commande
        JsonNode again = body(perform(MockMvcRequestBuilders.post("/api/v1/gigs/" + gigId + "/orders").header("Idempotency-Key", "o-1"),
                brand.accessToken(), Map.of("packageId", premium, "requirements", "Ton chaleureux")).andExpect(status().isCreated()));
        assertThat(again.get("bookingId").asText()).isEqualTo(order.get("bookingId").asText());
    }

    @Test
    void anUnverifiedCreatorCannotPublishAndOnlyTheOwnerEditsAGig() throws Exception {
        Account unverified = unverifiedCreator();
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        String mine = createGig(unverified, "Gig", 100, 200);
        String other = createGig(creator, "Autre gig", 100, 200);

        postJson("/api/v1/gigs/" + mine + "/publish", unverified.accessToken(), null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CREATOR_NOT_VERIFIED"));
        putJson("/api/v1/gigs/" + other, unverified.accessToken(), gigBody("Volé", 1, 2)).andExpect(status().isNotFound());
        postJson("/api/v1/gigs/" + other + "/publish", unverified.accessToken(), null).andExpect(status().isNotFound());
    }

    @Test
    void editingAGigSyncsItsPackagesAndAPausedGigCannotBeOrdered() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        String gigId = createGig(creator, "Gig", 150, 400);
        postJson("/api/v1/gigs/" + gigId + "/publish", creator.accessToken(), null).andExpect(status().isOk());

        JsonNode edited = body(putJson("/api/v1/gigs/" + gigId, creator.accessToken(), Map.of("title", "Gig v2", "description", "Mieux",
                "role", "VIDEOGRAPHER", "packages", List.of(Map.of("tier", "BASIC", "name", "Seul", "description", "Une vidéo",
                        "price", 120, "deliveryDays", 5, "revisions", 2)))).andExpect(status().isOk()));

        assertThat(edited.get("title").asText()).isEqualTo("Gig v2");
        assertThat(edited.get("packages")).hasSize(1);
        assertThat(edited.get("fromPrice").decimalValue()).isEqualByComparingTo("120");
        postJson("/api/v1/gigs/" + gigId + "/pause", creator.accessToken(), null).andExpect(jsonPath("$.status").value("PAUSED"));
        String packageId = edited.get("packages").get(0).get("id").asText();
        perform(MockMvcRequestBuilders.post("/api/v1/gigs/" + gigId + "/orders").header("Idempotency-Key", "o"), brand.accessToken(),
                Map.of("packageId", packageId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GIG_NOT_AVAILABLE"));
        postJson("/api/v1/gigs", creator.accessToken(), Map.of("title", "T", "description", "D", "role", "VIDEOGRAPHER", "packages",
                List.of(Map.of("tier", "BASIC", "name", "a", "description", "b", "price", 1, "deliveryDays", 1, "revisions", 0),
                        Map.of("tier", "BASIC", "name", "c", "description", "d", "price", 2, "deliveryDays", 1, "revisions", 0))))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ devis

    private JsonNode requestQuote(Account brand, Account creator) throws Exception {
        return body(postJson("/api/v1/quotes", brand.accessToken(), Map.of("creatorId", creatorIdOf(creator).toString(),
                "title", "Teaser produit", "description", "Un teaser de 15 secondes", "budgetHint", 300)).andExpect(status().isCreated()));
    }

    @Test
    void aQuoteIsNegotiatedInItsConversationThenAcceptedIntoABooking() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");

        JsonNode quote = requestQuote(brand, creator);
        String id = quote.get("id").asText();
        String conversationId = quote.get("conversationId").asText();
        assertThat(quote.get("status").asText()).isEqualTo("REQUESTED");

        // la négociation se fait avant toute réservation, par le chat existant
        postJson("/api/v1/conversations/" + conversationId + "/messages", creator.accessToken(),
                Map.of("messageType", "TEXT", "content", "Pouvez-vous préciser le format ?")).andExpect(status().isCreated());
        postJson("/api/v1/conversations/" + conversationId + "/messages", brand.accessToken(),
                Map.of("messageType", "TEXT", "content", "Format vertical 9:16")).andExpect(status().isCreated());
        postJson("/api/v1/quotes/" + id + "/accept", creator.accessToken(), null).andExpect(status().isForbidden());

        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(),
                Map.of("price", 350, "deliveryDays", 5, "message", "Prêt sous 5 jours", "validDays", 3))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OFFERED"));
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 320, "deliveryDays", 5))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(320)); // révision après discussion

        JsonNode accepted = body(perform(MockMvcRequestBuilders.post("/api/v1/quotes/" + id + "/accept").header("Idempotency-Key", "q-1"),
                brand.accessToken(), null).andExpect(status().isOk()));

        assertThat(accepted.get("status").asText()).isEqualTo("ACCEPTED");
        assertDirectBooking(bookingView(brand, accepted.get("bookingId").asText()), "Teaser produit", 320, "QUOTE");
        JsonNode mine = body(getJson("/api/v1/quotes", creator.accessToken()).andExpect(status().isOk()));
        assertThat(mine.get("content")).hasSize(1);
        assertThat(mine.get("content").get(0).get("brandName").asText()).isEqualTo("Acme");
    }

    @Test
    void anExpiredOfferCannotBeAcceptedButCanBeRenewed() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        String id = requestQuote(brand, creator).get("id").asText();
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 350, "deliveryDays", 5, "validDays", 1))
                .andExpect(status().isOk());

        clock.advance(Duration.ofDays(2));

        getJson("/api/v1/quotes/" + id, brand.accessToken()).andExpect(jsonPath("$.status").value("EXPIRED"));
        perform(MockMvcRequestBuilders.post("/api/v1/quotes/" + id + "/accept").header("Idempotency-Key", "q"), brand.accessToken(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 340, "deliveryDays", 5, "validDays", 7))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OFFERED"));
        perform(MockMvcRequestBuilders.post("/api/v1/quotes/" + id + "/accept").header("Idempotency-Key", "q2"), brand.accessToken(), null)
                .andExpect(status().isOk());
    }

    @Test
    void theExpiryJobMakesAnOverdueOfferDefinitiveNotifiesBothSidesAndKeepsAHistory() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        String id = requestQuote(brand, creator).get("id").asText();
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 350, "deliveryDays", 5, "validDays", 1))
                .andExpect(status().isOk());
        assertThat(quoteStatusInDatabase(id)).isEqualTo("OFFERED");

        clock.advance(Duration.ofDays(2));
        quoteService.expireOverdue();

        assertThat(quoteStatusInDatabase(id)).as("le statut est définitif en base, plus seulement calculé à la lecture").isEqualTo("EXPIRED");
        assertThat(notificationCount(brand.userId(), "QUOTE_EXPIRED")).isEqualTo(1);
        assertThat(notificationCount(creator.userId(), "QUOTE_EXPIRED")).isEqualTo(1);
        assertThat(quoteHistory(id)).containsExactly("REQUESTED>OFFERED", "OFFERED>EXPIRED");

        quoteService.expireOverdue(); // rejoué : rien de plus (un devis déjà expiré n'est plus sélectionné)
        assertThat(notificationCount(brand.userId(), "QUOTE_EXPIRED")).isEqualTo(1);
        assertThat(quoteHistory(id)).hasSize(2);
        // l'expiration est définitive : accepter reste refusé, une nouvelle offre est impossible depuis EXPIRED
        perform(MockMvcRequestBuilders.post("/api/v1/quotes/" + id + "/accept").header("Idempotency-Key", "exp"), brand.accessToken(), null)
                .andExpect(status().isConflict());
    }

    @Test
    void theExpiryJobLeavesARenewedOfferAlone() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        String id = requestQuote(brand, creator).get("id").asText();
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 350, "deliveryDays", 5, "validDays", 1))
                .andExpect(status().isOk());
        clock.advance(Duration.ofDays(2));
        postJson("/api/v1/quotes/" + id + "/offer", creator.accessToken(), Map.of("price", 340, "deliveryDays", 5, "validDays", 7))
                .andExpect(status().isOk());

        quoteService.expireOverdue();

        assertThat(quoteStatusInDatabase(id)).isEqualTo("OFFERED");
        assertThat(notificationCount(brand.userId(), "QUOTE_EXPIRED")).isZero();
    }

    @Test
    void everyStatusChangeOfAJobAndItsApplicationsIsRecordedAndNeverRewritten() throws Exception {
        Account brand = registerBrand("Acme");
        Account chosen = verifiedCreator("VIDEOGRAPHER", 300);
        Account other = verifiedCreator("VIDEOGRAPHER", 320);
        String jobId = createJob(brand, "Vidéo avec historique");
        String chosenApplication = apply(chosen, jobId, 400).get("id").asText();
        String otherApplication = apply(other, jobId, 350).get("id").asText();

        hire(brand, chosenApplication, "k-" + UUID.randomUUID());

        assertThat(history("JOB", jobId)).containsExactly("OPEN>FILLED");
        assertThat(history("APPLICATION", chosenApplication)).containsExactly("SUBMITTED>ACCEPTED");
        assertThat(history("APPLICATION", otherApplication)).containsExactly("SUBMITTED>REJECTED");
        assertThatThrownBy(() -> jdbc.update("UPDATE marketplace_status_history SET to_status = 'OPEN' WHERE entity_id = ?", UUID.fromString(jobId)))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM marketplace_status_history WHERE entity_id = ?", UUID.fromString(jobId)))
                .isInstanceOf(DataAccessException.class);
    }

    private String quoteStatusInDatabase(String id) {
        return jdbc.queryForObject("SELECT status FROM quotes WHERE id = ?", String.class, UUID.fromString(id));
    }

    private long notificationCount(UUID userId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND type = ?", Long.class, userId, type);
    }

    private List<String> quoteHistory(String id) {
        return history("QUOTE", id);
    }

    private List<String> history(String type, String id) {
        return jdbc.queryForList("SELECT from_status || '>' || to_status FROM marketplace_status_history WHERE entity_type = ? AND entity_id = ? ORDER BY changed_at, id",
                String.class, type, UUID.fromString(id));
    }

    @Test
    void quotesCanBeDeclinedOrWithdrawnAndStayPrivate() throws Exception {
        Account creator = verifiedCreator("VIDEOGRAPHER", 300);
        Account brand = registerBrand("Acme");
        Account stranger = registerBrand("Stranger");
        String declined = requestQuote(brand, creator).get("id").asText();
        String withdrawn = requestQuote(brand, creator).get("id").asText();

        postJson("/api/v1/quotes/" + declined + "/decline", creator.accessToken(), null).andExpect(jsonPath("$.status").value("DECLINED"));
        postJson("/api/v1/quotes/" + declined + "/offer", creator.accessToken(), Map.of("price", 1, "deliveryDays", 1))
                .andExpect(status().isConflict()); // statut final : transition interdite
        postJson("/api/v1/quotes/" + withdrawn + "/withdraw", brand.accessToken(), null).andExpect(jsonPath("$.status").value("WITHDRAWN"));
        postJson("/api/v1/quotes/" + withdrawn + "/decline", brand.accessToken(), null).andExpect(status().isConflict()); // pas d'offre à décliner
        getJson("/api/v1/quotes/" + declined, stranger.accessToken()).andExpect(status().isNotFound());
        getJson("/api/v1/quotes", stranger.accessToken()).andExpect(jsonPath("$.content.length()").value(0));
        postJson("/api/v1/conversations/" + requestQuote(brand, creator).get("conversationId").asText() + "/messages",
                stranger.accessToken(), Map.of("messageType", "TEXT", "content", "intrus")).andExpect(status().isNotFound());
    }

    @Test
    void aQuoteRequestNeedsAVerifiedCreator() throws Exception {
        Account brand = registerBrand("Acme");
        Account unverified = unverifiedCreator();

        postJson("/api/v1/quotes", brand.accessToken(), Map.of("creatorId", creatorIdOf(unverified).toString(), "title", "T",
                "description", "D")).andExpect(status().isNotFound());
        postJson("/api/v1/quotes", unverified.accessToken(), Map.of("creatorId", UUID.randomUUID().toString(), "title", "T",
                "description", "D")).andExpect(status().isForbidden());
    }
}
