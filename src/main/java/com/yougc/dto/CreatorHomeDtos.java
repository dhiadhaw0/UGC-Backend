package com.yougc.dto;

/**
 * Compléments de l'accueil d'un créateur (lecture seule, calculés par le serveur). Le reste de l'accueil vient des écrans
 * existants (gains, portefeuille, offres, avis, portfolio) : rien n'est dupliqué ici.
 */
public final class CreatorHomeDtos {

    private CreatorHomeDtos() {
    }

    /**
     * {@code profileViewsLast7Days} : nombre de marques DIFFÉRENTES qui ont consulté le profil ces 7 derniers jours. Aucune
     * identité n'est jamais donnée, et le nombre est omis tant qu'il est inférieur au seuil de confidentialité (3) : « une
     * marque » serait identifiable. {@code estimatedValidationDays} : médiane, en jours (au moins 1), du délai entre
     * l'inscription et la première validation des 20 derniers créateurs validés ; omis sous 5 validations connues
     * (rien n'est inventé).
     */
    public record CreatorHomeView(Long profileViewsLast7Days, Integer estimatedValidationDays) {
    }
}
