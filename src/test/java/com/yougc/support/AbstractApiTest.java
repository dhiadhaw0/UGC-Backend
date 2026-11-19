package com.yougc.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.enums.AccountStatus;
import com.yougc.enums.UserType;
import com.yougc.security.JwtService;
import com.yougc.service.UserService;
import com.yougc.dto.UserView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Aides pour appeler l'API en JSON et créer des comptes prêts à l'emploi (inscrits, vérifiés, connectés). */
public abstract class AbstractApiTest extends AbstractIntegrationTest {

    public static final String PASSWORD = "Sup3rSecret!";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected UserService userService;

    @Autowired
    protected TestData testData;

    @Autowired
    protected JwtService jwtService;

    @Autowired
    protected TestEvents events;

    /** Compte connecté : jetons + identifiants. */
    public record Account(UUID userId, String email, String accessToken, String refreshToken) {
    }

    protected static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.yougc.com";
    }

    // ---- requêtes ----

    protected ResultActions perform(MockHttpServletRequestBuilder builder, String token, Object body) throws Exception {
        if (token != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    protected ResultActions getJson(String url, String token) throws Exception {
        return perform(get(url), token, null);
    }

    protected ResultActions postJson(String url, String token, Object body) throws Exception {
        return perform(post(url), token, body);
    }

    protected ResultActions putJson(String url, String token, Object body) throws Exception {
        return perform(put(url), token, body);
    }

    protected ResultActions deleteJson(String url, String token) throws Exception {
        return perform(delete(url), token, null);
    }

    protected JsonNode body(ResultActions result) throws Exception {
        MvcResult r = result.andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ---- fixtures ----

    protected Account registerBrand(String company) throws Exception {
        String email = uniqueEmail("brand");
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "BRAND",
                "firstName", "Brand", "lastName", "Owner", "companyName", company)).andExpect(status().isCreated());
        return verifyAndLogin(email);
    }

    protected Account registerCreator(String displayName, String primaryRole) throws Exception {
        String email = uniqueEmail("creator");
        postJson("/api/v1/auth/register", null, Map.of("email", email, "password", PASSWORD, "userType", "CREATOR",
                "firstName", "Crea", "lastName", "Tor", "displayName", displayName, "primaryRole", primaryRole))
                .andExpect(status().isCreated());
        return verifyAndLogin(email);
    }

    protected Account adminAccount() throws Exception {
        String email = uniqueEmail("admin");
        userService.createAdminIfAbsent(email, PASSWORD);
        return login(email, PASSWORD);
    }

    protected Account verifyAndLogin(String email) throws Exception {
        String token = mailbox.lastToken(email).orElseThrow(() -> new IllegalStateException("no verification mail"));
        postJson("/api/v1/auth/verify-email", null, Map.of("token", token)).andExpect(status().isNoContent());
        return login(email, PASSWORD);
    }

    protected Account login(String email, String password) throws Exception {
        JsonNode r = body(postJson("/api/v1/auth/login", null, Map.of("email", email, "password", password))
                .andExpect(status().isOk()));
        return new Account(UUID.fromString(r.get("user").get("id").asText()), email,
                r.get("accessToken").asText(), r.get("refreshToken").asText());
    }

    /** Id du profil créateur (≠ id utilisateur). */
    protected UUID creatorIdOf(Account creator) throws Exception {
        return UUID.fromString(body(getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(status().isOk())).get("id").asText());
    }

    /** Valide un créateur via l'API admin. */
    protected void verifyCreator(Account admin, UUID creatorId) throws Exception {
        postJson("/api/v1/admin/creators/" + creatorId + "/verify", admin.accessToken(),
                Map.of("decision", "VERIFIED")).andExpect(status().isOk());
    }

    /** Jeton d'accès d'un créateur inséré directement en base (sans passer par l'inscription et le login). */
    protected Account accountOfCreator(UUID creatorId) {
        UUID userId = testData.userIdOf(creatorId);
        String token = jwtService.issue(new UserView(userId, "fx@test.yougc.com", UserType.CREATOR, null, null, null,
                null, true, AccountStatus.ACTIVE, null, null)).value();
        return new Account(userId, "fx@test.yougc.com", token, null);
    }
}
