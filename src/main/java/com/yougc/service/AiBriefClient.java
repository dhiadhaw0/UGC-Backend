package com.yougc.service;

import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.BriefRequest;
import com.yougc.dto.AiDtos.BriefResponse;
import com.yougc.exception.AiUnavailableException;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** Adaptateur du {@code POST /v1/brief/generate} (LLM) : délai plus long que le scoring, sortie vérifiée. */
@Service
public class AiBriefClient {

    private final AiHttpClient http;
    private final AiProperties props;

    public AiBriefClient(AiHttpClient http, AiProperties props) {
        this.http = http;
        this.props = props;
    }

    public BriefResponse generate(BriefRequest request) {
        return http.post("ai-brief", "/v1/brief/generate", request, BriefResponse.class,
                Duration.ofMillis(props.briefTimeoutMs()), AiBriefClient::verify);
    }

    private static void verify(BriefResponse response) {
        if (response == null || response.text() == null || response.text().isBlank() || response.text().length() > 8000
                || response.modelVersion() == null || response.modelVersion().isBlank()) {
            throw new AiUnavailableException("The AI service sent an unusable brief");
        }
    }
}
