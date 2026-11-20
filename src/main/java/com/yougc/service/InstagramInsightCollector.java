package com.yougc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.InsightProperties;
import com.yougc.enums.SocialPlatform;
import com.yougc.util.PostUrls;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.util.Optional;

/**
 * Instagram Graph API avec le jeton du créateur (compte professionnel, portée {@code instagram_basic} et
 * {@code instagram_manage_insights}). L'API identifie un média par son identifiant : on le retrouve en parcourant
 * {@code /me/media} (4 pages de 50 au plus) pour comparer les permaliens, puis on lit {@code likes}, {@code commentaires}
 * et les indicateurs {@code views}, {@code shares}, {@code saved}.
 */
@Service
public class InstagramInsightCollector implements InsightCollector {

    private static final int MAX_PAGES = 4;

    private final InsightProperties props;
    private final ObjectMapper mapper;
    private final RestClient http;

    public InstagramInsightCollector(InsightProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeoutMs());
        factory.setReadTimeout(props.readTimeoutMs());
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public SocialPlatform platform() {
        return SocialPlatform.INSTAGRAM;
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
        try {
            Optional<String> mediaId = findMedia(PostUrls.canonical(postUrl), accessToken);
            if (mediaId.isEmpty()) {
                return Optional.empty();
            }
            JsonNode media = get(props.instagramApiBase() + "/" + mediaId.get() + "?fields=like_count,comments_count", accessToken);
            JsonNode insights = get(props.instagramApiBase() + "/" + mediaId.get() + "/insights?metric=views,shares,saved", accessToken);
            long views = 0, shares = 0, saves = 0;
            for (JsonNode metric : insights.path("data")) {
                long value = metric.path("values").path(0).path("value").asLong(0);
                switch (metric.path("name").asText()) {
                    case "views" -> views = value;
                    case "shares" -> shares = value;
                    case "saved" -> saves = value;
                    default -> { /* indicateur non demandé */ }
                }
            }
            return Optional.of(new Metrics(views, media.path("like_count").asLong(0), media.path("comments_count").asLong(0), shares, saves));
        } catch (HttpClientErrorException e) {
            if (isAuthError(e)) {
                throw new SocialAuthExpiredException("Instagram refused the creator token");
            }
            throw new SocialUnavailableException("Instagram answered " + e.getStatusCode().value(), e);
        } catch (HttpStatusCodeException e) {
            throw new SocialUnavailableException("Instagram answered " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new SocialUnavailableException("Instagram did not answer", e);
        }
    }

    private Optional<String> findMedia(String wantedPermalink, String token) {
        String url = props.instagramApiBase() + "/me/media?fields=id,permalink&limit=50";
        for (int page = 0; page < MAX_PAGES && url != null; page++) {
            JsonNode body = get(url, token);
            for (JsonNode media : body.path("data")) {
                if (PostUrls.canonical(media.path("permalink").asText("")).equals(wantedPermalink)) {
                    return Optional.of(media.path("id").asText());
                }
            }
            url = body.path("paging").path("next").asText(null);
        }
        return Optional.empty();
    }

    private JsonNode get(String url, String token) {
        JsonNode body = http.get().uri(java.net.URI.create(url)).header("Authorization", "Bearer " + token).retrieve().body(JsonNode.class);
        return body == null ? mapper.createObjectNode() : body;
    }

    /** Jeton expiré ou révoqué : 401, ou 400/403 avec l'erreur OAuth 190 de Meta. */
    private boolean isAuthError(HttpClientErrorException e) {
        if (e.getStatusCode().value() == 401) {
            return true;
        }
        try {
            return mapper.readTree(e.getResponseBodyAsString()).path("error").path("code").asInt() == 190;
        } catch (IOException notJson) {
            return false;
        }
    }
}
