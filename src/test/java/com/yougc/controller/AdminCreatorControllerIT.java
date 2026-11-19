package com.yougc.controller;

import com.yougc.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminCreatorControllerIT extends AbstractApiTest {

    @Test
    void adminListsPendingCreatorsAndValidatesOne() throws Exception {
        Account admin = adminAccount();
        Account creator = registerCreator("To Validate", "MODEL");
        UUID id = creatorIdOf(creator);

        getJson("/api/v1/admin/creators?status=PENDING&size=100", admin.accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')].displayName").value("To Validate"))
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')].verificationStatus").value("PENDING"));
        // PENDING est le statut par défaut
        getJson("/api/v1/admin/creators?size=100", admin.accessToken())
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')]").isNotEmpty());

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "VERIFIED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));

        getJson("/api/v1/admin/creators?status=PENDING&size=100", admin.accessToken())
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')]").isEmpty());
        getJson("/api/v1/admin/creators?status=VERIFIED&size=100", admin.accessToken())
                .andExpect(jsonPath("$.content[?(@.id=='" + id + "')]").isNotEmpty());
    }

    @Test
    void adminCanRejectThenReverseTheDecision() throws Exception {
        Account admin = adminAccount();
        UUID id = creatorIdOf(registerCreator("Reversal", "MODEL"));

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(),
                Map.of("decision", "REJECTED", "reason", "Portfolio insuffisant"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("REJECTED"));
        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "VERIFIED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
    }

    @Test
    void forbiddenTransitionsAreRejectedWithAConflict() throws Exception {
        Account admin = adminAccount();
        UUID id = creatorIdOf(registerCreator("Twice", "MODEL"));
        verifyCreator(admin, id);

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "VERIFIED"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"))
                .andExpect(jsonPath("$.from").value("VERIFIED"))
                .andExpect(jsonPath("$.to").value("VERIFIED"));
    }

    @Test
    void decisionMustBeVerifiedOrRejected() throws Exception {
        Account admin = adminAccount();
        UUID id = creatorIdOf(registerCreator("Bad Decision", "MODEL"));

        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "PENDING"))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of("decision", "MAYBE"))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/admin/creators/" + id + "/verify", admin.accessToken(), Map.of())
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownCreatorIs404() throws Exception {
        Account admin = adminAccount();

        postJson("/api/v1/admin/creators/" + UUID.randomUUID() + "/verify", admin.accessToken(),
                Map.of("decision", "VERIFIED")).andExpect(status().isNotFound());
    }

    @Test
    void onlyAdminsCanUseTheAdminEndpoints() throws Exception {
        Account brand = registerBrand("Acme");
        Account creator = registerCreator("Self Promoter", "MODEL");
        UUID id = creatorIdOf(creator);

        getJson("/api/v1/admin/creators", brand.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/creators", creator.accessToken()).andExpect(status().isForbidden());
        getJson("/api/v1/admin/creators", null).andExpect(status().isUnauthorized());
        // un créateur ne peut pas se valider lui-même
        postJson("/api/v1/admin/creators/" + id + "/verify", creator.accessToken(), Map.of("decision", "VERIFIED"))
                .andExpect(status().isForbidden());

        getJson("/api/v1/creators/me", creator.accessToken())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    }

    @Test
    void invalidSortOnTheAdminListIsABadRequest() throws Exception {
        Account admin = adminAccount();

        getJson("/api/v1/admin/creators?sort=userId", admin.accessToken()).andExpect(status().isBadRequest());
    }
}
