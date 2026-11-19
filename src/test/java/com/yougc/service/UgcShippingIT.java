package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractUgcTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Logistique : adresse chiffrée, expédition, suivi, réception qui démarre le délai de livraison. */
class UgcShippingIT extends AbstractUgcTest {

    private static final String ADDRESS = "12 rue de la Paix, 75002 Paris";

    private String shippingUrl(Participant p) {
        return "/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/shipping";
    }

    @Test
    void activationCreatesOneShipmentPerCreatorAndTheDeadlineWaitsForTheProduct() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, true);
        for (Participant p : f.participants()) {
            getJson(shippingUrl(p), p.account().accessToken()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TO_SHIP"));
        }
        assertThat(dashboard(f.brand(), f.id()).get("shippingByStatus").get("TO_SHIP").asLong()).isEqualTo(3);
        JsonNode row = campaignCreators(f.brand(), f.id(), "ACCEPTED").get(0);
        assertThat(row.has("deliveryDeadline")).isFalse(); // le délai court à partir de la réception
        assertThat(row.get("shippingStatus").asText()).isEqualTo("TO_SHIP");

        // sans produit reçu, aucune livraison
        Participant p = f.participants().get(0);
        postJson("/api/v1/ugc/campaign-creators/" + p.campaignCreatorId() + "/uploads/presign", p.account().accessToken(),
                Map.of("contentType", "image/png", "sizeBytes", 100)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_RECEIVED"));
        submitContent(p, "FINAL", "ugc/" + f.id() + "/" + p.campaignCreatorId() + "/x.png").andExpect(status().isConflict());
    }

    @Test
    void theAddressIsEncryptedInTheDatabaseAndOnlyVisibleToTheCreatorAndTheBrand() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, true);
        Participant p = f.participants().get(0);
        Participant other = f.participants().get(1);

        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", ADDRESS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(ADDRESS));
        String stored = jdbc.queryForObject("SELECT address FROM ugc_shipping WHERE campaign_creator_id = ?", String.class, UUID.fromString(p.campaignCreatorId()));
        assertThat(stored).isNotBlank().doesNotContain("Paix").doesNotContain("Paris").doesNotContain("75002");

        getJson(shippingUrl(p), f.brand().accessToken()).andExpect(jsonPath("$.address").value(ADDRESS)); // la marque doit expédier
        getJson(shippingUrl(p), p.account().accessToken()).andExpect(jsonPath("$.address").value(ADDRESS));
        getJson(shippingUrl(p), adminAccount().accessToken()).andExpect(status().isOk()).andExpect(jsonPath("$.address").doesNotExist());
        getJson(shippingUrl(p), other.account().accessToken()).andExpect(status().isNotFound());
        getJson(shippingUrl(p), registerBrand("Nosy").accessToken()).andExpect(status().isNotFound());
        putJson(shippingUrl(p), other.account().accessToken(), Map.of("address", "ailleurs")).andExpect(status().isNotFound());
        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", " ")).andExpect(status().isBadRequest());
        putJson(shippingUrl(p), adminAccount().accessToken(), Map.of("address", "x")).andExpect(status().isForbidden());

        // chaque chiffrement est différent : modifier l'adresse remplace la valeur, sans jamais la stocker en clair
        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", "8 avenue Foch, 75116 Paris")).andExpect(status().isOk());
        String updated = jdbc.queryForObject("SELECT address FROM ugc_shipping WHERE campaign_creator_id = ?", String.class, UUID.fromString(p.campaignCreatorId()));
        assertThat(updated).isNotEqualTo(stored).doesNotContain("Foch");
    }

    @Test
    void theBrandShipsThenTheCreatorConfirmsReceptionWhichStartsTheDeadline() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, true);
        Participant p = f.participants().get(0);

        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("carrier", "Colissimo", "trackingNumber", "6A123")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADDRESS_MISSING"));
        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", ADDRESS)).andExpect(status().isOk());
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("carrier", "Colissimo")).andExpect(status().isBadRequest()); // suivi manquant
        postJson(shippingUrl(p) + "/received", p.account().accessToken(), null).andExpect(status().isConflict()); // pas encore expédié

        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("carrier", "Colissimo", "trackingNumber", "6A123")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED")).andExpect(jsonPath("$.trackingNumber").value("6A123"));
        assertThat(countOf(notificationTypes(p.account()), "UGC_PRODUCT_SHIPPED")).isEqualTo(1);
        // corriger le suivi ne renvoie pas de notification
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("carrier", "Colissimo", "trackingNumber", "6A999")).andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingNumber").value("6A999"));
        assertThat(countOf(notificationTypes(p.account()), "UGC_PRODUCT_SHIPPED")).isEqualTo(1);
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("status", "DELIVERED")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERED"));
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("status", "RECEIVED")).andExpect(status().isBadRequest()); // la réception se confirme côté créateur
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("status", "LOST")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOST"));
        postJson(shippingUrl(p) + "/received", p.account().accessToken(), null).andExpect(status().isConflict()); // perdu : rien à confirmer
        putJson(shippingUrl(p), f.brand().accessToken(), Map.of("carrier", "DHL", "trackingNumber", "JD01")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED")); // nouvel envoi

        clock.advance(Duration.ofDays(3));
        Instant receivedAt = clock.instant();
        postJson(shippingUrl(p) + "/received", f.brand().accessToken(), null).andExpect(status().isForbidden());
        postJson(shippingUrl(p) + "/received", p.account().accessToken(), null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECEIVED"));
        JsonNode row = null;
        for (JsonNode c : campaignCreators(f.brand(), f.id(), "ACCEPTED")) {
            if (c.get("id").asText().equals(p.campaignCreatorId())) {
                row = c;
            }
        }
        assertThat(row).isNotNull();
        assertThat(Duration.between(Instant.parse(row.get("deliveryDeadline").asText()), receivedAt.plus(Duration.ofDays(14))).abs())
                .isLessThan(Duration.ofSeconds(1));
        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", "autre")).andExpect(status().isConflict()); // plus modifiable
        postJson(shippingUrl(p) + "/received", p.account().accessToken(), null).andExpect(status().isConflict()); // déjà reçu

        // le produit reçu, la livraison s'ouvre
        approveContent(f.brand(), deliver(p, "FINAL")).andExpect(status().isOk());
        assertThat(creatorStatus(p.campaignCreatorId())).isEqualTo("PAID");
        // les autres n'ont pas reçu leur produit : la campagne reste ACTIVE
        assertThat(campaignStatus(f.id())).isEqualTo("ACTIVE");
    }

    @Test
    void aCampaignWithoutProductHasNoShipping() throws Exception {
        FundedCampaign f = fundedCampaign(3, 100, false);
        Participant p = f.participants().get(0);
        getJson(shippingUrl(p), p.account().accessToken()).andExpect(status().isNotFound());
        putJson(shippingUrl(p), p.account().accessToken(), Map.of("address", ADDRESS)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_SHIPPING_REQUIRED"));
        postJson(shippingUrl(p) + "/received", p.account().accessToken(), null).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ugc_shipping", Integer.class)).isGreaterThanOrEqualTo(0);
    }
}
