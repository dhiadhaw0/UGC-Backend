package com.yougc.service;

import com.yougc.config.AiProperties;
import org.springframework.stereotype.Service;

/**
 * Le service IA est utilisé si un administrateur l'a activé ({@code platform_settings.ai_enabled}, modifiable à chaud)
 * ET si son adresse et son jeton sont configurés. Sinon : formule Java et modèle de texte, aucun appel réseau.
 */
@Service
public class AiFeatureFlag {

    private final AiProperties props;
    private final PlatformSettingsService settings;

    public AiFeatureFlag(AiProperties props, PlatformSettingsService settings) {
        this.props = props;
        this.settings = settings;
    }

    public boolean enabled() {
        return props.configured() && settings.getBoolean(PlatformSettingsService.Keys.AI_ENABLED);
    }
}
