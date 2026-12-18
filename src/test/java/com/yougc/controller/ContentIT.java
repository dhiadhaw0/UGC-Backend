package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contenu public : lecture sans connexion, repli de langue, administration réservée à l'admin. */
class ContentIT extends AbstractApiTest {

    private static Map<String, Object> page(String kind, String slug, String language, String title, boolean published) {
        Map<String, Object> m = new HashMap<>();
        m.put("kind", kind);
        m.put("slug", slug);
        m.put("language", language);
        m.put("title", title);
        m.put("body", "## Titre\n\nTexte de la page.\n\n- un point");
        m.put("published", published);
        return m;
    }

    @Test
    void thePrivacyPolicyMentionsProfileViewsAndTestimonialsOnce() throws Exception {
        JsonNode fr = body(getJson("/api/v1/content/pages/LEGAL/PRIVACY?language=fr", null).andExpect(status().isOk()));
        String french = fr.get("body").asText();
        assertThat(french).contains("## 7. Consultations de profil et témoignages").contains("3 marques");
        assertThat(french.split("## 7\\. Consultations de profil et témoignages", -1)).as("ajoutée une seule fois").hasSize(2);
        assertThat(french).as("le texte d'origine reste en place").contains("## 6. Sécurité");

        JsonNode en = body(getJson("/api/v1/content/pages/LEGAL/PRIVACY?language=en", null).andExpect(status().isOk()));
        assertThat(en.get("body").asText()).contains("## 7. Profile views and testimonials").contains("3 brands")
                .contains("## 6. Security");
    }

    @Test
    void legalTextsAreReadableWithoutAnAccountAndFallBackToFrench() throws Exception {
        JsonNode terms = body(getJson("/api/v1/content/pages/LEGAL/TERMS?language=fr", null).andExpect(status().isOk()));
        assertThat(terms.get("language").asText()).isEqualTo("fr");
        assertThat(terms.get("body").asText()).isNotBlank();

        // pas de version arabe : la version française est servie, jamais une erreur
        JsonNode arabic = body(getJson("/api/v1/content/pages/LEGAL/TERMS?language=ar", null).andExpect(status().isOk()));
        assertThat(arabic.get("language").asText()).isEqualTo("fr");
        // langue inconnue = français
        getJson("/api/v1/content/pages/LEGAL/TERMS?language=de", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("fr"));
        getJson("/api/v1/content/pages/LEGAL/DOES-NOT-EXIST", null).andExpect(status().isNotFound());

        JsonNode faq = body(getJson("/api/v1/content/pages?kind=FAQ&language=en", null).andExpect(status().isOk()));
        assertThat(faq.size()).isPositive();
        assertThat(faq.get(0).has("body")).isFalse(); // la liste ne porte pas les corps
        getJson("/api/v1/content/pages?kind=NOPE", null).andExpect(status().isBadRequest());
    }

    @Test
    void adminManagesPagesAndVisitorsOnlySeePublishedOnes() throws Exception {
        Account admin = adminAccount();
        String slug = "it-" + System.nanoTime();

        JsonNode created = body(postJson("/api/v1/admin/content/pages", admin.accessToken(),
                page("ARTICLE", slug, "fr", "Brouillon", false)).andExpect(status().isCreated()));
        String id = created.get("id").asText();
        getJson("/api/v1/content/pages/ARTICLE/" + slug, null).andExpect(status().isNotFound()); // non publié

        postJson("/api/v1/admin/content/pages", admin.accessToken(), page("ARTICLE", slug, "fr", "Doublon", true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTENT_ALREADY_EXISTS"));

        putJson("/api/v1/admin/content/pages/" + id, admin.accessToken(), page("ARTICLE", slug, "fr", "Publié", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        getJson("/api/v1/content/pages/ARTICLE/" + slug, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Publié"));

        // une traduction anglaise prend le pas sur le français pour un lecteur anglophone
        postJson("/api/v1/admin/content/pages", admin.accessToken(), page("ARTICLE", slug, "en", "Published", true))
                .andExpect(status().isCreated());
        getJson("/api/v1/content/pages/ARTICLE/" + slug + "?language=en", null).andExpect(jsonPath("$.title").value("Published"));
        getJson("/api/v1/content/pages/ARTICLE/" + slug + "?language=ar", null).andExpect(jsonPath("$.title").value("Publié"));
        JsonNode list = body(getJson("/api/v1/content/pages?kind=ARTICLE&language=en", null));
        long mine = 0;
        for (JsonNode n : list) {
            if (n.get("slug").asText().equals(slug)) {
                mine++;
                assertThat(n.get("title").asText()).isEqualTo("Published");
            }
        }
        assertThat(mine).isEqualTo(1); // une seule entrée par identifiant

        Map<String, Object> bad = page("ARTICLE", "bad slug!", "fr", "x", true);
        postJson("/api/v1/admin/content/pages", admin.accessToken(), bad).andExpect(status().isBadRequest());
        bad = page("ARTICLE", slug + "x", "de", "x", true);
        postJson("/api/v1/admin/content/pages", admin.accessToken(), bad).andExpect(status().isBadRequest());

        deleteJson("/api/v1/admin/content/pages/" + id, admin.accessToken()).andExpect(status().isNoContent());
        getJson("/api/v1/content/pages/ARTICLE/" + slug + "?language=fr", null).andExpect(status().isNotFound()); // plus de page française (le repli est le français)
    }

    @Test
    void onlyAdminsCanWrite() throws Exception {
        Account brand = registerBrand("Content");
        Account creator = registerCreator("Content", "PHOTOGRAPHER");
        for (Account who : new Account[] {brand, creator}) {
            getJson("/api/v1/admin/content/pages", who.accessToken()).andExpect(status().isForbidden());
            postJson("/api/v1/admin/content/pages", who.accessToken(), page("FAQ", "x-1", "fr", "x", true))
                    .andExpect(status().isForbidden());
        }
        getJson("/api/v1/admin/content/pages", null).andExpect(status().isUnauthorized());
        postJson("/api/v1/admin/content/pages", null, page("FAQ", "x-1", "fr", "x", true)).andExpect(status().isUnauthorized());
    }
}
