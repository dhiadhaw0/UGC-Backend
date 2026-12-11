package com.yougc.controller;

import com.yougc.service.AuthService;
import com.yougc.dto.ClientInfo;
import com.yougc.dto.AuthDtos.EmailRequest;
import com.yougc.dto.AuthDtos.LoginRequest;
import com.yougc.dto.AuthDtos.LogoutRequest;
import com.yougc.dto.AuthDtos.RefreshRequest;
import com.yougc.dto.AuthDtos.RegisterRequest;
import com.yougc.dto.AuthDtos.RegisterResponse;
import com.yougc.dto.AuthDtos.ResetPasswordRequest;
import com.yougc.dto.AuthDtos.TokenResponse;
import com.yougc.dto.AuthDtos.VerifyEmailRequest;
import com.yougc.dto.UserView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
@SecurityRequirements // endpoints publics : pas de Bearer requis
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Inscription d'une marque ou d'un créateur (e-mail de vérification envoyé)")
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request) {
        UserView user = auth.register(new AuthService.RegisterCommand(
                request.email(), request.password(), request.userType(), request.firstName(), request.lastName(),
                request.phone(), request.companyName(), request.displayName(), request.primaryRole(),
                request.locale()));
        return new RegisterResponse(user.id(), user.email(), user.userType(), true);
    }

    @PostMapping("/login")
    @Operation(summary = "Connexion : JWT d'accès (15 min) + refresh token")
    public TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return toResponse(auth.login(request.email(), request.password(), clientOf(http)));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotation du refresh token (l'ancien est révoqué)")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        return toResponse(auth.refresh(request.refreshToken(), clientOf(http)));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Déconnexion : révoque le refresh token")
    public void logout(@Valid @RequestBody LogoutRequest request) {
        auth.logout(request.refreshToken());
    }

    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Valide l'adresse e-mail avec le jeton reçu par e-mail")
    public void verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        auth.verifyEmail(request.token());
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Renvoie l'e-mail de vérification (réponse identique que le compte existe ou non)")
    public void resendVerification(@Valid @RequestBody EmailRequest request) {
        auth.resendEmailVerification(request.email());
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Demande de réinitialisation du mot de passe (réponse identique que le compte existe ou non)")
    public void forgotPassword(@Valid @RequestBody EmailRequest request) {
        auth.forgotPassword(request.email());
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Définit un nouveau mot de passe avec le jeton reçu par e-mail (révoque toutes les sessions)")
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        auth.resetPassword(request.token(), request.newPassword());
    }

    private static ClientInfo clientOf(HttpServletRequest request) {
        return new ClientInfo(request.getRemoteAddr(), request.getHeader(HttpHeaders.USER_AGENT));
    }

    private static TokenResponse toResponse(AuthService.Session session) {
        return new TokenResponse(session.accessToken().value(), session.refreshToken().raw(), "Bearer",
                session.accessToken().expiresInSeconds(), session.user());
    }
}
