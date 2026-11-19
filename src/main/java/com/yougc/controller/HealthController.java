package com.yougc.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "health")
public class HealthController {

    private final Clock clock;

    public HealthController(Clock clock) {
        this.clock = clock;
    }

    @GetMapping("/health")
    @Operation(summary = "Liveness probe (public)")
    public HealthResponse health() {
        return new HealthResponse("UP", "yougc-backend", clock.instant());
    }

    public record HealthResponse(String status, String service, Instant time) {
    }
}
