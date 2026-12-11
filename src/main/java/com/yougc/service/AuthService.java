package com.yougc.service;

import com.yougc.dto.ClientInfo;
import com.yougc.security.JwtService;

import com.yougc.enums.AuthTokenType;
import com.yougc.entity.LoginEvent;
import com.yougc.event.EmailVerificationRequestedEvent;
import com.yougc.event.PasswordResetRequestedEvent;
import com.yougc.event.UserRegisteredEvent;
import com.yougc.repository.LoginEventRepository;
import com.yougc.enums.AccountStatus;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.UserType;
import com.yougc.exception.ApiException;
import com.yougc.dto.CredentialCheck;
import com.yougc.dto.UserView;
import com.yougc.util.SupportedLocales;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/** Inscription, connexion, rotation des jetons, vérification d'e-mail et mot de passe oublié (M01). */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final Duration EMAIL_VERIFY_TTL = Duration.ofHours(48);
    static final Duration PASSWORD_RESET_TTL = Duration.ofHours(1);

    private final UserService users;
    private final JwtService jwt;
    private final RefreshTokenService refreshTokens;
    private final OneTimeTokenService oneTimeTokens;
    private final LoginEventRepository loginEvents;
    private final ApplicationEventPublisher events;

    public AuthService(UserService users, JwtService jwt, RefreshTokenService refreshTokens,
                       OneTimeTokenService oneTimeTokens, LoginEventRepository loginEvents,
                       ApplicationEventPublisher events) {
        this.users = users;
        this.jwt = jwt;
        this.refreshTokens = refreshTokens;
        this.oneTimeTokens = oneTimeTokens;
        this.loginEvents = loginEvents;
        this.events = events;
    }

    public record RegisterCommand(String email, String password, UserType userType, String firstName, String lastName,
                                  String phone, String companyName, String displayName, CreativeRole primaryRole,
                                  String locale) {
    }

    public record Session(JwtService.AccessToken accessToken, RefreshTokenService.IssuedToken refreshToken,
                          UserView user) {
    }

    @Transactional
    public UserView register(RegisterCommand cmd) {
        if (cmd.userType() != UserType.BRAND && cmd.userType() != UserType.CREATOR) {
            throw badRequest("userType must be BRAND or CREATOR");
        }
        if (cmd.userType() == UserType.BRAND && isBlank(cmd.companyName())) {
            throw badRequest("companyName is required for a brand");
        }
        if (cmd.userType() == UserType.CREATOR && (isBlank(cmd.displayName()) || cmd.primaryRole() == null)) {
            throw badRequest("displayName and primaryRole are required for a creator");
        }
        UserView user = users.register(cmd.email(), cmd.password(), cmd.userType(),
                cmd.firstName(), cmd.lastName(), cmd.phone());
        if (cmd.locale() != null) {
            users.changeLocale(user.id(), SupportedLocales.of(cmd.locale()));
        }
        events.publishEvent(new UserRegisteredEvent(user.id(), user.userType(),
                cmd.companyName() == null ? null : cmd.companyName().trim(),
                cmd.displayName() == null ? null : cmd.displayName().trim(),
                cmd.primaryRole()));
        sendEmailVerification(user);
        return user;
    }

    /** noRollbackFor : les échecs de connexion (compteur, verrouillage, journal) doivent être persistés. */
    @Transactional(noRollbackFor = ApiException.class)
    public Session login(String email, String password, ClientInfo client) {
        CredentialCheck check = users.checkCredentials(email, password);
        UserView user = check.user();
        loginEvents.save(new LoginEvent(user == null ? null : user.id(), UserService.normalizeEmail(email),
                check.ok(), check.result().name(), client.ip(), client.userAgent()));
        switch (check.result()) {
            case OK -> {
                return newSession(user, client);
            }
            case LOCKED -> throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED",
                    "Too many failed attempts; the account is temporarily locked");
            case EMAIL_NOT_VERIFIED -> throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
                    "Please verify your e-mail address before signing in");
            case INACTIVE -> throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_INACTIVE",
                    "This account is not active");
            default -> throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Invalid e-mail or password");
        }
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawRefreshToken, ClientInfo client) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(rawRefreshToken, client);
        UserView user = users.getById(rotation.userId());
        if (user.status() != AccountStatus.ACTIVE) {
            refreshTokens.revokeAllForUser(user.id());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "The account is not active");
        }
        return new Session(jwt.issue(user), rotation.token(), user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokens.revoke(rawRefreshToken);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void verifyEmail(String rawToken) {
        users.markEmailVerified(oneTimeTokens.consume(rawToken, AuthTokenType.EMAIL_VERIFY));
    }

    /** Silencieux si l'e-mail est inconnu ou déjà vérifié (pas d'énumération de comptes). */
    @Transactional
    public void resendEmailVerification(String email) {
        users.findByEmail(email)
                .filter(u -> !u.emailVerified() && u.status() == AccountStatus.ACTIVE)
                .ifPresent(this::sendEmailVerification);
    }

    /** Silencieux si l'e-mail est inconnu (pas d'énumération de comptes). */
    @Transactional
    public void forgotPassword(String email) {
        users.findByEmail(email)
                .filter(u -> u.status() == AccountStatus.ACTIVE)
                .ifPresentOrElse(u -> {
                    String raw = oneTimeTokens.issue(u.id(), AuthTokenType.PASSWORD_RESET, PASSWORD_RESET_TTL);
                    events.publishEvent(new PasswordResetRequestedEvent(u.id(), u.email(), u.firstName(), raw,
                            users.localeOf(u.id())));
                }, () -> log.debug("Password reset requested for an unknown e-mail"));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void resetPassword(String rawToken, String newPassword) {
        var userId = oneTimeTokens.consume(rawToken, AuthTokenType.PASSWORD_RESET);
        users.changePassword(userId, newPassword);
        // Toutes les sessions existantes sont coupées : un mot de passe volé ne doit pas survivre au reset.
        refreshTokens.revokeAllForUser(userId);
    }

    private Session newSession(UserView user, ClientInfo client) {
        return new Session(jwt.issue(user), refreshTokens.issue(user.id(), client), user);
    }

    private void sendEmailVerification(UserView user) {
        String raw = oneTimeTokens.issue(user.id(), AuthTokenType.EMAIL_VERIFY, EMAIL_VERIFY_TTL);
        events.publishEvent(new EmailVerificationRequestedEvent(user.id(), user.email(), user.firstName(), raw,
                users.localeOf(user.id())));
    }

    private static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
