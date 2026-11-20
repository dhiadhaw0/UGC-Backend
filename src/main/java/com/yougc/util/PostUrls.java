package com.yougc.util;

import com.yougc.enums.SocialPlatform;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reconnaît le réseau et l'identifiant d'une publication à partir de son adresse. */
public final class PostUrls {

    private static final Pattern TIKTOK_VIDEO = Pattern.compile("/video/(\\d{6,25})");
    private static final Pattern YOUTUBE_PATH = Pattern.compile("^/(?:shorts|embed|live|v)/([A-Za-z0-9_-]{6,20})");
    private static final Pattern YOUTUBE_ID = Pattern.compile("^[A-Za-z0-9_-]{6,20}$");

    private PostUrls() {
    }

    public static Optional<SocialPlatform> platformOf(String url) {
        String host = hostOf(url);
        if (host == null) {
            return Optional.empty();
        }
        if (host.equals("tiktok.com") || host.endsWith(".tiktok.com")) {
            return Optional.of(SocialPlatform.TIKTOK);
        }
        if (host.equals("instagram.com") || host.endsWith(".instagram.com") || host.equals("instagr.am")) {
            return Optional.of(SocialPlatform.INSTAGRAM);
        }
        if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")) {
            return Optional.of(SocialPlatform.YOUTUBE);
        }
        return Optional.empty();
    }

    /** Identifiant d'une vidéo TikTok : {@code https://www.tiktok.com/@nom/video/7301234567890123456}. */
    public static Optional<String> tiktokVideoId(String url) {
        URI uri = parse(url);
        if (uri == null || uri.getPath() == null) {
            return Optional.empty();
        }
        Matcher m = TIKTOK_VIDEO.matcher(uri.getPath());
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** Identifiant d'une vidéo YouTube : {@code watch?v=ID}, {@code youtu.be/ID}, {@code /shorts/ID}. */
    public static Optional<String> youtubeVideoId(String url) {
        URI uri = parse(url);
        if (uri == null || uri.getHost() == null) {
            return Optional.empty();
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (host.equals("youtu.be")) {
            String id = path.replaceFirst("^/", "").split("/")[0];
            return YOUTUBE_ID.matcher(id).matches() ? Optional.of(id) : Optional.empty();
        }
        if (uri.getRawQuery() != null) {
            for (String pair : uri.getRawQuery().split("&")) {
                if (pair.startsWith("v=") && YOUTUBE_ID.matcher(pair.substring(2)).matches()) {
                    return Optional.of(pair.substring(2));
                }
            }
        }
        Matcher m = YOUTUBE_PATH.matcher(path);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** Adresse comparable : sans paramètres, sans fragment, sans barre finale, hôte en minuscules (permaliens Instagram). */
    public static String canonical(String url) {
        URI uri = parse(url);
        if (uri == null || uri.getHost() == null) {
            return url == null ? "" : url.trim();
        }
        String path = uri.getPath() == null ? "" : uri.getPath().replaceAll("/+$", "");
        return uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "") + path;
    }

    private static String hostOf(String url) {
        URI uri = parse(url);
        return uri == null || uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
    }

    private static URI parse(String url) {
        try {
            return url == null ? null : URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
