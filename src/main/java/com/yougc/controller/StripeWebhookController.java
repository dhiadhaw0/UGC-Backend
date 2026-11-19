package com.yougc.controller;

import com.yougc.service.StripeWebhookService;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Point d'entrée des webhooks Stripe. Public (pas de JWT) : l'authenticité est garantie par la signature
 * {@code Stripe-Signature}, vérifiée sur le corps BRUT (c'est pourquoi le corps est reçu en String).
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@Hidden
public class StripeWebhookController {

    private final StripeWebhookService webhooks;

    public StripeWebhookController(StripeWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/stripe")
    public Map<String, Boolean> stripe(@RequestBody String payload,
                                       @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        webhooks.handle(payload, signature);
        return Map.of("received", true);
    }
}
