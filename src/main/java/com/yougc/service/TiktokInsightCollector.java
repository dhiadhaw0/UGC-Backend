package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.config.InsightProperties;
import com.yougc.enums.SocialPlatform;
import com.yougc.util.PostUrls;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * TikTok Display API ({@code POST /v2/video/query/}) avec le jeton du créateur (portée {@code video.list}). TikTok ne
 * fournit pas les enregistrements : ils valent 0.
 */
@Service
public class TiktokInsightCollector implements InsightCollector {

    private final InsightProperties props;
    private final RestClient http;

    public TiktokInsightCollector(InsightProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeoutMs());
        factory.setReadTimeout(props.readTimeoutMs());
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.TIKTOK;
    }

    @Override
    public boolean needsCreatorToken() {
        return true;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public Optional<Metrics> fetch(String postUrl, String accessToken) {
        Optional<String> id = PostUrls.tiktokVideoId(postUrl);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        try {
            JsonNode body = http.post()
                    .uri(props.tiktokApiBase() + "/v2/video/query/?fields=id,view_count,like_count,comment_count,share_count")
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("filters", Map.of("video_ids", List.of(id.get()))))
                    .retrieve().body(JsonNode.class);
            JsonNode video = body == null ? null : body.path("data").path("videos").path(0);
            if (video == null || video.isMissingNode() || video.isNull()) {
                return Optional.empty();
            }
            return Optional.of(new Metrics(video.path("view_count").asLong(0), video.path("like_count").asLong(0),
                    video.path("comment_count").asLong(0), video.path("share_count").asLong(0), 0));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
                throw new SocialAuthExpiredException("TikTok refused the creator token (" + e.getStatusCode().value() + ")");
            }
            throw new SocialUnavailableException("TikTok answered " + e.getStatusCode().value(), e);
        } catch (HttpStatusCodeException e) {
            throw new SocialUnavailableException("TikTok answered " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new SocialUnavailableException("TikTok did not answer", e);
        }
    }
}
