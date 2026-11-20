package com.yougc.service;

import com.yougc.enums.SocialPlatform;

import java.util.Optional;

/**
 * Lecture des statistiques d'une publication par l'API d'un réseau social. Une implémentation par réseau.
 */
public interface InsightCollector {

    SocialPlatform platform();

    /** Faut-il un jeton du créateur ? (YouTube : non, statistiques publiques lues avec la clé de la plateforme.) */
    boolean needsCreatorToken();

    /** Le collecteur peut-il fonctionner avec la configuration actuelle ? */
    boolean available();

    /**
     * @param accessToken jeton du créateur (null si {@link #needsCreatorToken()} est faux)
     * @return les statistiques, ou vide si la publication est introuvable (supprimée, privée)
     * @throws SocialAuthExpiredException le jeton est refusé : le créateur doit se reconnecter
     * @throws SocialUnavailableException le réseau ne répond pas ou refuse temporairement (quota, panne) : on réessaiera
     */
    Optional<Metrics> fetch(String postUrl, String accessToken);

    record Metrics(long views, long likes, long comments, long shares, long saves) {
    }

    class SocialAuthExpiredException extends RuntimeException {
        public SocialAuthExpiredException(String message) {
            super(message);
        }
    }

    class SocialUnavailableException extends RuntimeException {
        public SocialUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }

        public SocialUnavailableException(String message) {
            super(message);
        }
    }
}
