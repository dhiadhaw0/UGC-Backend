package com.yougc.security;

import com.yougc.dto.Actor;
import com.yougc.enums.UserType;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** Accès à l'utilisateur authentifié (JWT d'accès : {@code sub} = id utilisateur, claim {@code role}). */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) {
            throw new AuthenticationCredentialsNotFoundException("No authenticated user");
        }
        return UUID.fromString(jwt.getSubject());
    }

    /** Utilisateur connecté et son type (BRAND / CREATOR / ADMIN), pour les services. */
    public static Actor actor() {
        UUID id = id();
        for (UserType type : UserType.values()) {
            if (hasRole(type.name())) {
                return new Actor(id, type);
            }
        }
        throw new AuthenticationCredentialsNotFoundException("No recognised role");
    }

    public static boolean hasRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        String expected = "ROLE_" + role;
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (authority.getAuthority().equals(expected)) {
                return true;
            }
        }
        return false;
    }
}
