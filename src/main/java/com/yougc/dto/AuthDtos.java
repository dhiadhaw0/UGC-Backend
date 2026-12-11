package com.yougc.dto;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.UserType;
import com.yougc.util.PhoneRules;
import com.yougc.util.SupportedLocales;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** DTO de l'API d'authentification. */
public final class AuthDtos {

    /** 8 à 72 caractères (limite BCrypt), au moins une lettre et un chiffre. */
    public static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d).{8,72}$";
    public static final String PASSWORD_MESSAGE = "must be 8-72 characters with at least one letter and one digit";

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String password,
            @NotNull UserType userType,
            @Size(max = 100) String firstName,
            @Size(max = 100) String lastName,
            @Size(max = 30) @Pattern(regexp = PhoneRules.REGEX, message = PhoneRules.MESSAGE) String phone,
            @Size(max = 200) String companyName,
            @Size(max = 100) String displayName,
            CreativeRole primaryRole,
            @Pattern(regexp = SupportedLocales.PATTERN, message = SupportedLocales.PATTERN_MESSAGE) String locale) {
    }

    public record RegisterResponse(UUID userId, String email, UserType userType, boolean emailVerificationRequired) {
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record LogoutRequest(@NotBlank String refreshToken) {
    }

    public record VerifyEmailRequest(@NotBlank String token) {
    }

    public record EmailRequest(@NotBlank @Email String email) {
    }

    public record ResetPasswordRequest(
            @NotBlank String token,
            @NotBlank @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String newPassword) {
    }

    public record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresIn, UserView user) {
    }
}
