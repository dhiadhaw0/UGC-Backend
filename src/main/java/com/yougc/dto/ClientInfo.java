package com.yougc.dto;

/** Origine d'une requête d'authentification (journal des connexions, refresh tokens). */
public record ClientInfo(String ip, String userAgent) {

    private static final int MAX_IP = 64;
    private static final int MAX_AGENT = 300;

    public ClientInfo {
        ip = truncate(ip, MAX_IP);
        userAgent = truncate(userAgent, MAX_AGENT);
    }

    public static ClientInfo unknown() {
        return new ClientInfo(null, null);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
