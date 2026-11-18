package com.yougc.common.web;

import com.yougc.common.exception.BusinessRuleException;
import com.yougc.common.exception.ConflictException;
import com.yougc.common.exception.IllegalStateTransitionException;
import com.yougc.common.exception.ResourceNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contrat des erreurs d'API : RFC 7807 (application/problem+json) avec un code stable. */
class GlobalExceptionHandlerTest {

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void illegalTransitionIs409WithDetails() throws Exception {
        mvc.perform(get("/t/transition"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"))
                .andExpect(jsonPath("$.entity").value("Booking"))
                .andExpect(jsonPath("$.from").value("COMPLETED"))
                .andExpect(jsonPath("$.to").value("PENDING"));
    }

    @Test
    void notFoundIs404() throws Exception {
        mvc.perform(get("/t/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void businessRuleIs422WithItsOwnCode() throws Exception {
        mvc.perform(get("/t/rule"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BUDGET_TOO_LOW"));
    }

    @Test
    void conflictIs409() throws Exception {
        mvc.perform(get("/t/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"));
    }

    @Test
    void beanValidationIs400WithFieldErrors() throws Exception {
        mvc.perform(post("/t/validate").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
    }

    @Test
    void unexpectedErrorsNeverLeakDetails() throws Exception {
        mvc.perform(get("/t/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"));
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/t/transition")
        void transition() {
            throw new IllegalStateTransitionException("Booking", "COMPLETED", "PENDING");
        }

        @GetMapping("/t/missing")
        void missing() {
            throw new ResourceNotFoundException("Booking", "42");
        }

        @GetMapping("/t/rule")
        void rule() {
            throw new BusinessRuleException("BUDGET_TOO_LOW", "Budget is too low");
        }

        @GetMapping("/t/conflict")
        void conflict() {
            throw new ConflictException("DUPLICATE", "Already exists");
        }

        @PostMapping("/t/validate")
        void validate(@Valid @RequestBody Payload payload) {
        }

        @GetMapping("/t/boom")
        void boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }

    record Payload(@NotBlank String name) {
    }
}
