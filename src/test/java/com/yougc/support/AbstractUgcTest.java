package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.service.OfferService;
import com.yougc.service.UgcCampaignService;
import com.yougc.service.UgcDeliveryService;
import com.yougc.service.UgcProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Aides pour les campagnes UGC : vivier de créateurs, campagne prête, offres, financement par webhook, livraisons. */
public abstract class AbstractUgcTest extends AbstractDeliveryTest {

    @Autowired
    protected OfferService offerService;

    @Autowired
    protected UgcDeliveryService ugcDeliveryService;

    @Autowired
    protected UgcCampaignService ugcCampaignService;

    /** Un participant d'une campagne : son compte, son id de créateur et son id de créateur de campagne. */
    public record Participant(UUID creatorId, Account account, String campaignCreatorId) {
    }

    @BeforeEach
    void freshCreatorPool() {
        testData.clearCreators(); // la shortlist ne doit voir que les créateurs du test en cours
        // La cadence d'envoi (offres sur la dernière minute) est globale : les offres des tests précédents, datées de
        // l'horloge simulée, ne doivent pas réduire le quota de celui-ci.
        jdbc.update("UPDATE campaign_creators SET offered_at = offered_at - interval '1 day' WHERE offered_at IS NOT NULL");
        // La file d'envoi et les expirations sont globales : on neutralise les restes des tests précédents.
        jdbc.update("UPDATE campaign_creators SET offer_queued_at = NULL WHERE offered_at IS NULL AND offer_queued_at IS NOT NULL");
        jdbc.update("UPDATE campaign_creators SET offer_expires_at = now() + interval '100 years' WHERE status = 'PENDING' AND offered_at IS NOT NULL");
    }

    protected void categorize(UUID creatorId, String category) {
        jdbc.update("INSERT INTO creator_category_mapping (creator_id, category_id) SELECT ?, id FROM creator_categories WHERE name = ?",
                creatorId, category);
    }

    protected void tag(UUID creatorId, String type, String value) {
        jdbc.update("INSERT INTO creator_tag_mapping (creator_id, tag_id) SELECT ?, id FROM creator_tags WHERE type = ? AND value = ?",
                creatorId, type, value);
    }

    // ------------------------------------------------------------------ vivier

    /** Créateur vérifié, payable, avec un profil UGC TikTok (audience 70 % France). */
    protected UUID ugcCreator(double price, long views) {
        return ugcCreator(price, views, "TIKTOK", true);
    }

    protected UUID ugcCreator(double price, long views, String platform, boolean verified) {
        UUID id = testData.creator("UGC_CREATOR", "STANDARD", "Paris", price, price + 50, 4.5, 5, true, verified);
        jdbc.update("""
                INSERT INTO ugc_creator_profiles (creator_id, handle, platform, tier, avg_views, engagement_rate, price_per_video, audience_geo)
                VALUES (?, ?, ?, ?, ?, 0.05, ?, '{"FR": 0.7}'::jsonb)""", id, "@fx" + id.toString().substring(0, 8), platform,
                UgcProfileService.tierOf(views).name(), views, BigDecimal.valueOf(price));
        return id;
    }

    protected List<UUID> ugcCreators(int count, double price, long views) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(ugcCreator(price, views));
        }
        return ids;
    }

    // ------------------------------------------------------------------ campagne

    protected Map<String, Object> campaignBody(int creators, int budget, boolean ships) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Lancement été");
        body.put("objective", ships ? "PRODUCT_SEEDING" : "UGC_CREATION");
        body.put("productType", "Beauty");
        body.put("productDescription", "Sérum hydratant");
        body.put("expectedCreators", creators);
        body.put("budgetTotal", budget);
        body.put("tone", "Fun");
        body.put("platforms", List.of("TIKTOK"));
        body.put("targetCountries", List.of("FR"));
        body.put("formats", List.of("video"));
        body.put("shipsProduct", ships);
        return body;
    }

    protected String createCampaign(Account brand, int creators, int budget, boolean ships) throws Exception {
        return body(postJson("/api/v1/ugc/campaigns", brand.accessToken(), campaignBody(creators, budget, ships))
                .andExpect(status().isCreated())).get("id").asText();
    }

    /** Brief généré + shortlist automatique confirmée : la campagne est en MATCHING avec ses créateurs PENDING. */
    protected void matchCampaign(Account brand, String campaignId) throws Exception {
        postJson("/api/v1/ugc/campaigns/" + campaignId + "/brief/generate", brand.accessToken(), null).andExpect(status().isOk());
        postJson("/api/v1/ugc/campaigns/" + campaignId + "/shortlist/confirm", brand.accessToken(), null).andExpect(status().isOk());
    }

    protected JsonNode campaign(Account who, String campaignId) throws Exception {
        return body(getJson("/api/v1/ugc/campaigns/" + campaignId, who.accessToken()).andExpect(status().isOk()));
    }

    protected String campaignStatus(String campaignId) {
        return jdbc.queryForObject("SELECT status FROM ugc_campaigns WHERE id = ?", String.class, UUID.fromString(campaignId));
    }

    /** Tous les créateurs de la campagne (toutes les pages). */
    protected List<JsonNode> campaignCreators(Account brand, String campaignId, String status) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        for (int page = 0; ; page++) {
            JsonNode p = body(getJson("/api/v1/ugc/campaigns/" + campaignId + "/creators?size=100&page=" + page
                    + (status == null ? "" : "&status=" + status), brand.accessToken()).andExpect(status().isOk()));
            p.get("content").forEach(out::add);
            if (page + 1 >= p.get("totalPages").asInt()) {
                return out;
            }
        }
    }

    // ------------------------------------------------------------------ offres

    /** Met toutes les offres en file puis les envoie en avançant l'horloge d'une minute entre deux lots. */
    protected int sendAllOffers(Account brand, String campaignId) throws Exception {
        postJson("/api/v1/ugc/campaigns/" + campaignId + "/offers", brand.accessToken(), null).andExpect(status().isOk());
        int total = 0;
        for (int guard = 0; guard < 10; guard++) {
            int sent = offerService.dispatchQueued();
            total += sent;
            if (sent == 0 && guard > 0) {
                break;
            }
            clock.advance(Duration.ofSeconds(61));
        }
        return total;
    }

    protected ResultActions respond(Account creator, String campaignCreatorId, boolean accept) throws Exception {
        return postJson("/api/v1/ugc/offers/" + campaignCreatorId + (accept ? "/accept" : "/decline"), creator.accessToken(), null);
    }

    /** Offres envoyées, puis tous les créateurs en attente acceptent. */
    protected List<Participant> offerAndAcceptAll(Account brand, String campaignId) throws Exception {
        sendAllOffers(brand, campaignId);
        List<Participant> accepted = new ArrayList<>();
        for (JsonNode c : campaignCreators(brand, campaignId, "PENDING")) {
            UUID creatorId = UUID.fromString(c.get("creatorId").asText());
            Participant p = new Participant(creatorId, accountOfCreator(creatorId), c.get("id").asText());
            respond(p.account(), p.campaignCreatorId(), true).andExpect(status().isOk());
            accepted.add(p);
        }
        return accepted;
    }

    // ------------------------------------------------------------------ financement

    /** Dépôt de la marque puis webhook payment_intent.succeeded : la campagne passe ACTIVE. */
    protected JsonNode fund(Account brand, String campaignId) throws Exception {
        JsonNode pi = body(perform(MockMvcRequestBuilders.post("/api/v1/ugc/campaigns/" + campaignId + "/pay")
                .header("Idempotency-Key", "ugc-pay-" + UUID.randomUUID()), brand.accessToken(), null).andExpect(status().isOk()));
        long cents = new BigDecimal(pi.get("amount").asText()).movePointRight(2).longValueExact();
        webhook(succeeded(newEventId(), pi.get("paymentIntentId").asText(), cents)).andExpect(status().isOk());
        return pi;
    }

    /** Campagne complète jusqu'au séquestre : créateurs, brief, offres acceptées, dépôt. */
    protected record FundedCampaign(Account brand, String id, List<Participant> participants) {
    }

    protected FundedCampaign fundedCampaign(int creators, double price, boolean ships) throws Exception {
        ugcCreators(creators, price, 20_000);
        Account brand = registerBrand("UGC Brand");
        String id = createCampaign(brand, creators, (int) Math.ceil(creators * price * 1.2), ships);
        matchCampaign(brand, id);
        List<Participant> participants = offerAndAcceptAll(brand, id);
        fund(brand, id);
        return new FundedCampaign(brand, id, participants);
    }

    protected UUID campaignPaymentId(String campaignId) {
        return jdbc.queryForObject("SELECT id FROM payments WHERE ugc_campaign_id = ? AND status <> 'FAILED'", UUID.class, UUID.fromString(campaignId));
    }

    // ------------------------------------------------------------------ contenus

    protected String uploadContent(Participant p, int size) throws Exception {
        return uploadVia("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/uploads/presign", p.account(), "image/png", size);
    }

    protected ResultActions submitContent(Participant p, String type, String key) throws Exception {
        return postJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/deliverables", p.account().accessToken(),
                Map.of("storageKey", key, "type", type));
    }

    /** Envoie un fichier puis l'enregistre ; renvoie l'id du contenu. */
    protected String deliver(Participant p, String type) throws Exception {
        return body(submitContent(p, type, uploadContent(p, 2048)).andExpect(status().isCreated())).get("id").asText();
    }

    protected ResultActions approveContent(Account brand, String deliverableId) throws Exception {
        return postJson("/api/v1/ugc/deliverables/" + deliverableId + "/approve", brand.accessToken(), null);
    }

    protected ResultActions reviseContent(Account brand, String deliverableId, String comment) throws Exception {
        return postJson("/api/v1/ugc/deliverables/" + deliverableId + "/request-revision", brand.accessToken(), Map.of("comment", comment));
    }

    protected String creatorStatus(String campaignCreatorId) {
        return jdbc.queryForObject("SELECT status FROM campaign_creators WHERE id = ?", String.class, UUID.fromString(campaignCreatorId));
    }

    protected JsonNode dashboard(Account brand, String campaignId) throws Exception {
        return body(getJson("/api/v1/ugc/campaigns/" + campaignId + "/dashboard", brand.accessToken()).andExpect(status().isOk()));
    }
}
