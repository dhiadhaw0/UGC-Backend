package com.yougc.listener;

import com.yougc.event.UserRegisteredEvent;
import com.yougc.enums.UserType;
import com.yougc.entity.Brand;
import com.yougc.entity.Creator;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.CreatorRepository;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;

/**
 * Crée le profil marque ou créateur dans la transaction d'inscription (listener synchrone :
 * si la création du profil échoue, l'inscription est annulée en entier).
 */
@Component
public class ProfileRegistrationListener {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_USERNAME_ATTEMPTS = 20;

    private final BrandRepository brands;
    private final CreatorRepository creators;

    public ProfileRegistrationListener(BrandRepository brands, CreatorRepository creators) {
        this.brands = brands;
        this.creators = creators;
    }

    @EventListener
    public void onUserRegistered(UserRegisteredEvent event) {
        if (event.userType() == UserType.BRAND) {
            brands.save(new Brand(event.userId(), event.companyName()));
        } else if (event.userType() == UserType.CREATOR) {
            creators.save(new Creator(event.userId(), event.displayName(),
                    availableUsername(event.displayName()), event.primaryRole()));
        }
    }

    private String availableUsername(String displayName) {
        String base = slug(displayName);
        String candidate = base;
        for (int i = 0; i < MAX_USERNAME_ATTEMPTS; i++) {
            if (!creators.existsByUsernameIgnoreCase(candidate)) {
                return candidate;
            }
            String suffix = "_" + (1000 + RANDOM.nextInt(9000));
            candidate = base.substring(0, Math.min(base.length(), 30 - suffix.length())) + suffix;
        }
        throw new IllegalStateException("Could not generate a unique username");
    }

    /** « Élodie Martin » -> « elodie_martin » (3 à 30 caractères : a-z, 0-9, '_'). */
    static String slug(String displayName) {
        String ascii = Normalizer.normalize(displayName, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (slug.length() < 3) {
            slug = ("creator_" + slug).replaceAll("_+$", "");
        }
        return slug.length() > 30 ? slug.substring(0, 30) : slug;
    }
}
