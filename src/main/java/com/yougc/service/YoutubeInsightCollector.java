package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.config.InsightProperties;
import com.yougc.enums.SocialPlatform;
import com.yougc.util.PostUrls;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;

/**
 * YouTube Data API v3 : statistiques publiques d'une vidéo ({@code videos.list?part=statistics}) lues avec la clé de la
 * plateforme, sans autorisation du créateur. YouTube ne fournit ni partages ni enregistrements : ils valent 0.
 */
@Service
public class YoutubeInsightCollector implements InsightCollector {

    private final InsightProperties props;
    private final RestClient http;

    public YoutubeInsightCollector(InsightProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeoutMs());
        factory.setReadTimeout(props.readTimeoutMs());
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.YOUTUBE;
    }

    @Override
    public boolean needsCreatorToken() {
        return false;
    }

    @Override
    public boolean available() {
        return props.youtubeDataKey() != null && !props.youtubeDataKey().isBlank();
    }

    @Override
    public Optional<Metrics> fetch(String postUrl, String accessToken) {
        Optional<String> id = PostUrls.youtubeVideoId(postUrl);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        try {
            JsonNode body = http.get().uri(props.youtubeApiBase() + "/youtube/v3/videos?part=statistics&id={id}&key={key}", id.get(), props.youtubeDataKey())
                    .retrieve().body(JsonNode.class);
            JsonNode item = body == null ? null : body.path("items").path(0);
            if (item == null || item.isMissingNode() || item.isNull()) {
                return Optional.empty();
            }
            JsonNode stats = item.path("statistics");
            return Optional.of(new Metrics(stats.path("viewCount").asLong(0), stats.path("likeCount").asLong(0),
                    stats.path("commentCount").asLong(0), 0, 0));
        } catch (HttpStatusCodeException e) {
            // 403 quotaExceeded, 5xx : on réessaiera plus tard (la clé est celle de la plateforme, jamais celle du créateur)
            throw new SocialUnavailableException("YouTube answered " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new SocialUnavailableException("YouTube did not answer", e);
        }
    }
}
