package com.yougc.service;

import com.yougc.enums.AdminRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Lecture du rôle d'administration d'un compte ({@code users.admin_role} ; NULL = SUPER). */
@Service
public class AdminRoles {

    private final JdbcClient jdbc;

    public AdminRoles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Rôle effectif d'un administrateur. Un administrateur sans rôle enregistré (NULL) est SUPER (rétrocompatibilité) ;
     * un compte inconnu, suspendu, supprimé ou qui n'est pas administrateur n'a <b>aucun</b> rôle ({@code null}).
     */
    public AdminRole roleOf(UUID userId) {
        if (userId == null) {
            return null;
        }
        return jdbc.sql("SELECT admin_role FROM users WHERE id = :id AND user_type = 'ADMIN' AND status = 'ACTIVE'")
                .param("id", userId)
                .query((rs, n) -> {
                    String value = rs.getString(1);
                    return value == null ? AdminRole.SUPER : AdminRole.valueOf(value);
                }).optional().orElse(null);
    }
}
