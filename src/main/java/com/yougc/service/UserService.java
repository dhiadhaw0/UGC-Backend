package com.yougc.service;

import com.yougc.dto.CredentialCheck;
import com.yougc.dto.UserView;

import com.yougc.enums.AccountStatus;
import com.yougc.enums.UserType;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.entity.User;
import com.yougc.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Gestion des comptes (M01). Seul point d'accès aux utilisateurs pour les autres modules. */
@Service
public class UserService {

    /** Hash factice : on fait le même travail BCrypt quand l'e-mail est inconnu (anti-énumération par le temps). */
    private final String dummyHash;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final PlatformSettingsService settings;
    private final Clock clock;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder,
                       PlatformSettingsService settings, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.settings = settings;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing-equalization");
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public UserView register(String email, String rawPassword, UserType type,
                             String firstName, String lastName, String phone) {
        String normalized = normalizeEmail(email);
        if (users.existsByEmailIgnoreCase(normalized)) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "An account already exists for this e-mail");
        }
        User user = new User(normalized, passwordEncoder.encode(rawPassword), type, firstName, lastName, phone);
        return toView(users.saveAndFlush(user));
    }

    /** Création d'un administrateur (amorçage) : e-mail considéré comme vérifié. */
    @Transactional
    public UserView createAdminIfAbsent(String email, String rawPassword) {
        String normalized = normalizeEmail(email);
        return users.findByEmailIgnoreCase(normalized).map(this::toView).orElseGet(() -> {
            User admin = new User(normalized, passwordEncoder.encode(rawPassword), UserType.ADMIN, "Admin", null, null);
            admin.verifyEmail();
            return toView(users.saveAndFlush(admin));
        });
    }

    @Transactional(readOnly = true)
    public UserView getById(UUID id) {
        return toView(find(id));
    }

    @Transactional(readOnly = true)
    public Optional<UserView> findByEmail(String email) {
        return users.findByEmailIgnoreCase(normalizeEmail(email)).map(this::toView);
    }

    @Transactional
    public UserView updateProfile(UUID id, String firstName, String lastName, String phone, String avatarUrl) {
        User user = find(id);
        user.updateProfile(firstName, lastName, phone, avatarUrl);
        return toView(user);
    }

    /** Langue des e-mails et notifications (fr par défaut). */
    @Transactional(readOnly = true)
    public String localeOf(UUID id) {
        return find(id).getLocale();
    }

    @Transactional
    public void changeLocale(UUID id, String locale) {
        find(id).changeLocale(locale);
    }

    @Transactional
    public void markEmailVerified(UUID id) {
        find(id).verifyEmail();
    }

    /** Change le mot de passe et lève un éventuel verrouillage. */
    @Transactional
    public void changePassword(UUID id, String rawPassword) {
        find(id).changePasswordHash(passwordEncoder.encode(rawPassword));
    }

    /**
     * Vérifie les identifiants, met à jour (et persiste) le compteur d'échecs et le verrouillage.
     * Retourne un résultat plutôt que de lever : la transaction est donc toujours validée.
     */
    @Transactional
    public CredentialCheck checkCredentials(String email, String rawPassword) {
        Instant now = clock.instant();
        Optional<User> found = users.findByEmailIgnoreCase(normalizeEmail(email));
        if (found.isEmpty()) {
            passwordEncoder.matches(rawPassword, dummyHash);
            return new CredentialCheck(CredentialCheck.Result.BAD_CREDENTIALS, null);
        }
        User user = found.get();
        user.clearExpiredLock(now);
        if (user.isLocked(now)) {
            return new CredentialCheck(CredentialCheck.Result.LOCKED, toView(user));
        }
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            int max = settings.getInt(PlatformSettingsService.Keys.LOGIN_MAX_FAILED_ATTEMPTS);
            Duration lock = Duration.ofMinutes(settings.getInt(PlatformSettingsService.Keys.LOGIN_LOCK_MINUTES));
            boolean nowLocked = user.registerFailedLogin(now, max, lock);
            return new CredentialCheck(nowLocked ? CredentialCheck.Result.LOCKED : CredentialCheck.Result.BAD_CREDENTIALS,
                    toView(user));
        }
        if (user.getStatus() != AccountStatus.ACTIVE) {
            return new CredentialCheck(CredentialCheck.Result.INACTIVE, toView(user));
        }
        if (!user.isEmailVerified()) {
            return new CredentialCheck(CredentialCheck.Result.EMAIL_NOT_VERIFIED, toView(user));
        }
        user.registerSuccessfulLogin(now);
        return new CredentialCheck(CredentialCheck.Result.OK, toView(user));
    }

    private User find(UUID id) {
        return users.findById(id).orElseThrow(() -> new ResourceNotFoundException("user", id));
    }

    private UserView toView(User u) {
        return new UserView(u.getId(), u.getEmail(), u.getUserType(), u.getFirstName(), u.getLastName(),
                u.getPhone(), u.getAvatarUrl(), u.isEmailVerified(), u.getStatus(), u.getLastLoginAt(), u.getCreatedAt());
    }
}
