package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.AiProperties;
import com.yougc.exception.AiRejectedException;
import com.yougc.exception.AiUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Appel HTTP du service IA : jeton partagé, délai maximal, 2 essais, circuit breaker (un par fonction : le brief,
 * plus lent, ne doit pas ouvrir le circuit du scoring). Toute panne devient une {@link AiUnavailableException}.
 */
@Component
public class AiHttpClient {

    private static final Logger log = LoggerFactory.getLogger(AiHttpClient.class);

    private final AiProperties props;
    private final ObjectMapper mapper;
    private final CircuitBreakerRegistry breakers;
    private final RetryRegistry retries;
    private final MeterRegistry metrics;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    public AiHttpClient(AiProperties props, ObjectMapper mapper, CircuitBreakerRegistry breakers, RetryRegistry retries,
                        MeterRegistry metrics) {
        this.props = props;
        this.mapper = mapper;
        this.breakers = breakers;
        this.retries = retries;
        this.metrics = metrics;
    }

    public boolean configured() {
        return props.configured();
    }

    /**
     * @param name    nom du circuit breaker (« ai-score », « ai-brief »)
     * @param timeout délai maximal d'une tentative
     * @param verifier contrôle de la réponse, à l'intérieur de la protection : une réponse incohérente est une panne
     *                 (nouvelle tentative, compte pour le circuit breaker)
     */
    public <T> T post(String name, String path, Object body, Class<T> type, Duration timeout, Consumer<T> verifier) {
        if (!props.configured()) {
            throw new AiUnavailableException("The AI service is not configured (AI_SERVICE_URL / AI_SERVICE_TOKEN)");
        }
        final String json;
        try {
            json = mapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize the AI request", e);
        }
        CircuitBreaker breaker = breakers.circuitBreaker(name);
        Retry retry = retries.retry(name);
        Supplier<T> attempt = () -> {
            T answer = send(path, json, type, timeout);
            verifier.accept(answer);
            return answer;
        };
        Supplier<T> guarded = Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(breaker, attempt));
        long started = System.nanoTime();
        String outcome = "ok";
        try {
            return guarded.get();
        } catch (CallNotPermittedException e) {
            outcome = "circuit_open";
            throw new AiUnavailableException("The AI service circuit breaker is open (" + name + ")", e);
        } catch (AiRejectedException e) {
            outcome = "rejected";
            throw e;
        } catch (AiUnavailableException e) {
            outcome = "unavailable";
            throw e;
        } finally {
            Timer.builder("yougc.ai.requests").tag("name", name).tag("outcome", outcome).register(metrics)
                    .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        }
    }

    private <T> T send(String path, String json, Class<T> type, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(props.baseUrl().replaceAll("/+$", "") + path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + props.token())
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiUnavailableException("The call to the AI service was interrupted", e);
        } catch (IOException e) { // inclut HttpTimeoutException et les erreurs de connexion
            throw new AiUnavailableException("The AI service did not answer (" + e.getClass().getSimpleName() + ")", e);
        }
        int status = response.statusCode();
        if (status / 100 == 2) {
            try {
                return mapper.readValue(response.body(), type);
            } catch (JsonProcessingException e) {
                throw new AiUnavailableException("The AI service sent an unreadable answer", e);
            }
        }
        if (status == 429 || status / 100 == 5) {
            throw new AiUnavailableException("The AI service answered " + status);
        }
        log.warn("The AI service rejected {} with status {}", path, status);
        throw new AiRejectedException(status, "The AI service rejected the request (" + status + ")");
    }
}
