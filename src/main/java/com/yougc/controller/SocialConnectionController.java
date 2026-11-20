package com.yougc.controller;

import com.yougc.dto.SocialDtos.ConnectSocialRequest;
import com.yougc.dto.SocialDtos.SocialConnectionView;
import com.yougc.enums.SocialPlatform;
import com.yougc.security.CurrentUser;
import com.yougc.service.SocialConnectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Connexion d'un créateur à ses réseaux : permet la lecture automatique des statistiques de ses publications. */
@RestController
@RequestMapping("/api/v1/creators/me/social-connections")
@PreAuthorize("hasRole('CREATOR')")
@Tag(name = "analytics")
public class SocialConnectionController {

    private final SocialConnectionService connections;

    public SocialConnectionController(SocialConnectionService connections) {
        this.connections = connections;
    }

    @GetMapping
    @Operation(summary = "Mes connexions aux réseaux (état seulement, jamais de jeton)")
    public List<SocialConnectionView> mine() {
        return connections.mine(CurrentUser.id());
    }

    @PutMapping("/{platform}")
    @Operation(summary = "Enregistre (ou remplace) le jeton obtenu avec le SDK du réseau : il est chiffré et jamais renvoyé")
    public SocialConnectionView connect(@PathVariable SocialPlatform platform, @Valid @RequestBody ConnectSocialRequest request) {
        return connections.connect(CurrentUser.id(), platform, request);
    }

    @DeleteMapping("/{platform}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Révoque la connexion : le jeton est supprimé et les statistiques ne sont plus lues automatiquement")
    public void disconnect(@PathVariable SocialPlatform platform) {
        connections.disconnect(CurrentUser.id(), platform);
    }
}
