package com.yougc.service;

import com.yougc.dto.AdminUserDtos.AdminSelfView;
import com.yougc.dto.AdminUserDtos.AdminUserDetail;
import com.yougc.dto.AdminUserDtos.AdminUserRow;
import com.yougc.dto.AdminUserDtos.CreateAdministratorRequest;
import com.yougc.dto.AdminUserDtos.UserStatusEntry;
import com.yougc.dto.PageResponse;
import com.yougc.enums.AccountStatus;
import com.yougc.enums.AdminRole;
import com.yougc.enums.UserType;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.security.AdminScopes;
import com.yougc.security.TokenRevocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Gestion des comptes par l'administration : recherche, suspension / réactivation (avec historique et audit), rôles
 * d'administration et création d'administrateurs. La suspension coupe l'accès tout de suite : jeton d'accès révoqué,
 * jetons de rafraîchissement révoqués ; la connexion refuse déjà un compte qui n'est pas {@code ACTIVE}.
 */
@Service
public class AdminUserService {

    private static final Logger log = LoggerFactory.getLogger(AdminUserService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final JdbcClient jdbc;
    private final AuditService audit;
    private final AdminRoles adminRoles;
    private final TokenRevocation revocation;
    private final RefreshTokenService refreshTokens;
    private final UserService users;

    public AdminUserService(JdbcClient jdbc, AuditService audit, AdminRoles adminRoles, TokenRevocation revocation,
                            RefreshTokenService refreshTokens, UserService users) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.adminRoles = adminRoles;
        this.revocation = revocation;
        this.refreshTokens = refreshTokens;
        this.users = users;
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public AdminSelfView self(UUID adminUserId) {
        AdminRole role = adminRoles.roleOf(adminUserId);
        String email = jdbc.sql("SELECT email FROM users WHERE id = :id").param("id", adminUserId)
                .query(String.class).optional().orElse("");
        return new AdminSelfView(adminUserId, email, role, AdminScopes.sectionsFor(role));
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserRow> search(String q, UserType type, AccountStatus status, Pageable pageable) {
        int size = Math.max(1, Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
        int page = Math.max(0, pageable.getPageNumber());
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        String text = q == null ? "" : q.trim();
        if (!text.isEmpty()) {
            where.append(" AND (lower(u.email) LIKE :pattern ESCAPE '\\'"
                    + " OR lower(concat_ws(' ', u.first_name, u.last_name)) LIKE :pattern ESCAPE '\\'"
                    + " OR lower(c.display_name) LIKE :pattern ESCAPE '\\'"
                    + " OR lower(c.username) LIKE :pattern ESCAPE '\\'"
                    + " OR lower(b.company_name) LIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(text.toLowerCase(java.util.Locale.ROOT)) + "%");
        }
        if (type != null) {
            where.append(" AND u.user_type = :type");
            params.put("type", type.name());
        }
        if (status != null) {
            where.append(" AND u.status = :status");
            params.put("status", status.name());
        }
        String from = " FROM users u LEFT JOIN creators c ON c.user_id = u.id LEFT JOIN brands b ON b.user_id = u.id";
        long total = jdbc.sql("SELECT count(*)" + from + where).params(params).query(Long.class).single();
        params.put("limit", size);
        params.put("offset", (long) page * size);
        List<AdminUserRow> rows = jdbc.sql("SELECT u.id, u.email, u.user_type, u.status, u.admin_role, u.email_verified,"
                        + " u.last_login_at, u.created_at,"
                        + " COALESCE(c.display_name, b.company_name, NULLIF(trim(concat_ws(' ', u.first_name, u.last_name)), '')) AS display_name"
                        + from + where + " ORDER BY u.created_at DESC, u.id LIMIT :limit OFFSET :offset")
                .params(params)
                .query((rs, n) -> new AdminUserRow(rs.getObject("id", UUID.class), rs.getString("email"),
                        UserType.valueOf(rs.getString("user_type")), AccountStatus.valueOf(rs.getString("status")),
                        rs.getString("display_name"), roleOf(rs.getString("admin_role"), rs.getString("user_type")),
                        rs.getBoolean("email_verified"), instant(rs.getTimestamp("last_login_at")),
                        instant(rs.getTimestamp("created_at"))))
                .list();
        int pages = (int) ((total + size - 1) / size);
        return new PageResponse<>(rows, page, size, total, pages);
    }

    @Transactional(readOnly = true)
    public AdminUserDetail detail(UUID userId) {
        AdminUserDetail base = jdbc.sql("SELECT u.id, u.email, u.user_type, u.status, u.admin_role, u.email_verified,"
                        + " u.first_name, u.last_name, u.phone, u.last_login_at, u.created_at,"
                        + " c.id AS creator_id, c.verification_status, b.id AS brand_id,"
                        + " COALESCE(c.display_name, b.company_name, NULLIF(trim(concat_ws(' ', u.first_name, u.last_name)), '')) AS display_name"
                        + " FROM users u LEFT JOIN creators c ON c.user_id = u.id LEFT JOIN brands b ON b.user_id = u.id"
                        + " WHERE u.id = :id")
                .param("id", userId)
                .query((rs, n) -> {
                    String verification = rs.getString("verification_status");
                    return new AdminUserDetail(rs.getObject("id", UUID.class), rs.getString("email"),
                            UserType.valueOf(rs.getString("user_type")), AccountStatus.valueOf(rs.getString("status")),
                            rs.getString("display_name"), rs.getString("first_name"), rs.getString("last_name"),
                            rs.getString("phone"), roleOf(rs.getString("admin_role"), rs.getString("user_type")),
                            rs.getBoolean("email_verified"), instant(rs.getTimestamp("last_login_at")),
                            instant(rs.getTimestamp("created_at")), rs.getObject("creator_id", UUID.class),
                            verification == null ? null : VerificationStatus.valueOf(verification),
                            rs.getObject("brand_id", UUID.class), List.of());
                }).optional().orElseThrow(() -> new ResourceNotFoundException("user", userId));
        List<UserStatusEntry> history = jdbc.sql("SELECT h.id, h.from_status, h.to_status, h.reason, h.actor_id,"
                        + " a.email AS actor_email, h.created_at FROM user_status_history h"
                        + " JOIN users a ON a.id = h.actor_id WHERE h.user_id = :id ORDER BY h.created_at DESC, h.id")
                .param("id", userId)
                .query((rs, n) -> new UserStatusEntry(rs.getObject("id", UUID.class),
                        AccountStatus.valueOf(rs.getString("from_status")), AccountStatus.valueOf(rs.getString("to_status")),
                        rs.getString("reason"), rs.getObject("actor_id", UUID.class), rs.getString("actor_email"),
                        instant(rs.getTimestamp("created_at"))))
                .list();
        return new AdminUserDetail(base.id(), base.email(), base.userType(), base.status(), base.displayName(),
                base.firstName(), base.lastName(), base.phone(), base.adminRole(), base.emailVerified(),
                base.lastLoginAt(), base.createdAt(), base.creatorId(), base.verificationStatus(), base.brandId(), history);
    }

    // ------------------------------------------------------------------ suspension

    @Transactional
    public AdminUserDetail suspend(UUID actorId, UUID userId, String reason) {
        if (actorId.equals(userId)) {
            throw new BusinessRuleException("CANNOT_SUSPEND_SELF", "An administrator cannot suspend their own account");
        }
        Target target = lockTarget(userId);
        requireManageable(actorId, target);
        if (target.status == AccountStatus.DELETED) {
            throw new ConflictException("USER_DELETED", "A deleted account cannot be changed");
        }
        if (target.status == AccountStatus.SUSPENDED) {
            throw new ConflictException("USER_ALREADY_SUSPENDED", "This account is already suspended");
        }
        if (target.userType == UserType.ADMIN && target.effectiveRole() == AdminRole.SUPER && otherActiveSupers(userId) == 0) {
            throw new BusinessRuleException("LAST_SUPER_ADMIN", "At least one active super administrator must remain");
        }
        changeStatus(actorId, target, AccountStatus.SUSPENDED, reason, "USER_SUSPENDED");
        // l'accès coupe tout de suite : jeton d'accès (liste de révocation) et jetons de rafraîchissement
        revocation.revoke(userId);
        refreshTokens.revokeAllForUser(userId);
        log.info("User {} suspended by admin {}", userId, actorId);
        return detail(userId);
    }

    @Transactional
    public AdminUserDetail reactivate(UUID actorId, UUID userId, String reason) {
        Target target = lockTarget(userId);
        requireManageable(actorId, target);
        if (target.status == AccountStatus.DELETED) {
            throw new ConflictException("USER_DELETED", "A deleted account cannot be changed");
        }
        if (target.status == AccountStatus.ACTIVE) {
            throw new ConflictException("USER_NOT_SUSPENDED", "This account is not suspended");
        }
        changeStatus(actorId, target, AccountStatus.ACTIVE, reason, "USER_REACTIVATED");
        jdbc.sql("UPDATE users SET failed_login_attempts = 0, locked_until = NULL WHERE id = :id")
                .param("id", userId).update();
        // la suspension avait inscrit le compte sur la liste de révocation (durée d'un jeton d'accès) : la personne peut se reconnecter
        revocation.clear(userId);
        log.info("User {} reactivated by admin {}", userId, actorId);
        return detail(userId);
    }

    // ------------------------------------------------------------------ administrateurs

    @Transactional
    public AdminUserDetail changeAdminRole(UUID actorId, UUID userId, AdminRole role) {
        if (actorId.equals(userId)) {
            throw new BusinessRuleException("CANNOT_CHANGE_OWN_ROLE", "An administrator cannot change their own role");
        }
        Target target = lockTarget(userId);
        if (target.userType != UserType.ADMIN) {
            throw new BusinessRuleException("NOT_AN_ADMINISTRATOR", "Only administrator accounts have an administrator role");
        }
        if (target.status != AccountStatus.ACTIVE) {
            throw new ConflictException("USER_NOT_ACTIVE", "The account must be active");
        }
        AdminRole before = target.effectiveRole();
        if (before == AdminRole.SUPER && role != AdminRole.SUPER && otherActiveSupers(userId) == 0) {
            throw new BusinessRuleException("LAST_SUPER_ADMIN", "At least one active super administrator must remain");
        }
        jdbc.sql("UPDATE users SET admin_role = :role, updated_at = now() WHERE id = :id")
                .param("role", role.name()).param("id", userId).update();
        audit.record(actorId, "ADMIN_ROLE_CHANGED", "User", userId, Map.of("role", before.name()), Map.of("role", role.name()));
        return detail(userId);
    }

    @Transactional
    public AdminUserDetail createAdministrator(UUID actorId, CreateAdministratorRequest request) {
        var created = users.register(request.email(), request.password(), UserType.ADMIN,
                blankToNull(request.firstName()), blankToNull(request.lastName()), null);
        users.markEmailVerified(created.id());
        jdbc.sql("UPDATE users SET admin_role = :role WHERE id = :id")
                .param("role", request.role().name()).param("id", created.id()).update();
        audit.record(actorId, "ADMIN_CREATED", "User", created.id(), Map.of(), Map.of("role", request.role().name()));
        return detail(created.id());
    }

    // ------------------------------------------------------------------ interne

    private record Target(UUID id, UserType userType, AccountStatus status, AdminRole role) {
        AdminRole effectiveRole() {
            return userType == UserType.ADMIN && role == null ? AdminRole.SUPER : role;
        }
    }

    /** Lit le compte sous verrou : deux suspensions ou changements de rôle simultanés ne se croisent pas. */
    private Target lockTarget(UUID userId) {
        return jdbc.sql("SELECT user_type, status, admin_role FROM users WHERE id = :id FOR UPDATE").param("id", userId)
                .query((rs, n) -> new Target(userId, UserType.valueOf(rs.getString("user_type")),
                        AccountStatus.valueOf(rs.getString("status")),
                        rs.getString("admin_role") == null ? null : AdminRole.valueOf(rs.getString("admin_role"))))
                .optional().orElseThrow(() -> new ResourceNotFoundException("user", userId));
    }

    /** Un administrateur ne se gère que par un SUPER ; marques et créateurs par tout rôle autorisé par la matrice. */
    private void requireManageable(UUID actorId, Target target) {
        if (target.userType == UserType.ADMIN && adminRoles.roleOf(actorId) != AdminRole.SUPER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_TARGET_FORBIDDEN",
                    "Only a super administrator can manage another administrator");
        }
    }

    private void changeStatus(UUID actorId, Target target, AccountStatus to, String reason, String action) {
        String note = blankToNull(reason);
        jdbc.sql("UPDATE users SET status = :to, updated_at = now() WHERE id = :id")
                .param("to", to.name()).param("id", target.id).update();
        jdbc.sql("INSERT INTO user_status_history (user_id, from_status, to_status, reason, actor_id)"
                        + " VALUES (:user, :from, :to, :reason, :actor)")
                .param("user", target.id).param("from", target.status.name()).param("to", to.name())
                .param("reason", note).param("actor", actorId).update();
        Map<String, Object> after = new HashMap<>();
        after.put("status", to.name());
        if (note != null) {
            after.put("reason", note);
        }
        audit.record(actorId, action, "User", target.id, Map.of("status", target.status.name()), after);
    }

    private long otherActiveSupers(UUID excluded) {
        return jdbc.sql("SELECT count(*) FROM users WHERE user_type = 'ADMIN' AND status = 'ACTIVE'"
                        + " AND COALESCE(admin_role, 'SUPER') = 'SUPER' AND id <> :id")
                .param("id", excluded).query(Long.class).single();
    }

    private static AdminRole roleOf(String column, String userType) {
        if (!"ADMIN".equals(userType)) {
            return null;
        }
        return column == null ? AdminRole.SUPER : AdminRole.valueOf(column);
    }

    private static java.time.Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Les jokers {@code % _ \} d'une saisie sont des caractères ordinaires. */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

}
