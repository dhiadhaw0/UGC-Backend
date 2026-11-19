package com.yougc.event;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.UserType;

import java.util.UUID;

/**
 * Publié (dans la transaction d'inscription) quand un compte est créé : le module profile crée le profil
 * marque ou créateur correspondant.
 */
public record UserRegisteredEvent(
        UUID userId,
        UserType userType,
        String companyName,
        String displayName,
        CreativeRole primaryRole) {
}
