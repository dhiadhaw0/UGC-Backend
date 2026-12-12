package com.yougc.service;

import com.yougc.dto.PaymentDtos.OnboardingLinkView;
import com.yougc.dto.PaymentDtos.PayoutAccountView;
import com.yougc.entity.Creator;
import com.yougc.entity.CreatorPayoutAccount;
import com.yougc.enums.PayoutOnboardingStatus;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorPayoutAccountRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.service.PaymentGateway.PayoutAccountData;
import com.yougc.service.PaymentGateway.OnboardingLinkData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Onboarding Stripe Connect (Express) des créateurs. Un créateur sans compte {@code payouts_enabled} (et qui n'a pas choisi le portefeuille) ne peut pas
 * être proposé ni invité (désactivable avec le paramètre {@code require_payout_account}).
 */
@Service
public class PayoutAccountService {

    private final CreatorPayoutAccountRepository accounts;
    private final CreatorRepository creators;
    private final UserService users;
    private final PaymentGateways gateways;
    private final PlatformSettingsService settings;
    private final String appBaseUrl;

    public PayoutAccountService(CreatorPayoutAccountRepository accounts, CreatorRepository creators, UserService users,
                                PaymentGateways gateways, PlatformSettingsService settings,
                                @Value("${yougc.app.base-url:http://localhost:3000}") String appBaseUrl) {
        this.accounts = accounts;
        this.creators = creators;
        this.users = users;
        this.gateways = gateways;
        this.settings = settings;
        this.appBaseUrl = appBaseUrl;
    }

    /** Crée le compte connecté si besoin (une seule fois) et renvoie un lien d'onboarding Stripe tout neuf. */
    @Transactional
    public OnboardingLinkView startOnboarding(UUID userId) {
        Creator creator = creatorOf(userId);
        CreatorPayoutAccount account = accounts.findByCreatorId(creator.getId()).orElseGet(() -> {
            PaymentGateway gateway = gateways.active();
            PayoutAccountData created = gateway.createPayoutAccount(users.getById(userId).email(),
                    creator.getCountry(), Map.of("creator_id", creator.getId().toString()), "acct-" + creator.getId());
            return accounts.saveAndFlush(new CreatorPayoutAccount(creator.getId(), gateway.provider(), created.id()));
        });
        OnboardingLinkData link = gateways.forProvider(account.getProvider()).createOnboardingLink(account.getStripeAccountId(),
                appBaseUrl + "/payout/refresh", appBaseUrl + "/payout/return");
        return new OnboardingLinkView(link.url(), link.expiresAt(), toView(account));
    }

    /** État du compte, rafraîchi depuis Stripe (au retour de l'onboarding, sans attendre le webhook). */
    @Transactional
    public PayoutAccountView status(UUID userId) {
        Creator creator = creatorOf(userId);
        Optional<CreatorPayoutAccount> account = accounts.findByCreatorId(creator.getId());
        if (account.isEmpty()) {
            return new PayoutAccountView(PayoutOnboardingStatus.NOT_STARTED, false, false, false);
        }
        PayoutAccountData fresh = gateways.forProvider(account.get().getProvider()).retrievePayoutAccount(account.get().getStripeAccountId());
        account.get().sync(fresh.chargesEnabled(), fresh.payoutsEnabled(), fresh.detailsSubmitted(), fresh.restricted());
        return toView(account.get());
    }

    /** Webhook account.updated. Compte inconnu : ignoré (pas un compte de la plateforme). */
    @Transactional
    public void onAccountUpdated(String stripeAccountId, boolean charges, boolean payouts, boolean details, boolean restricted) {
        accounts.findByStripeAccountId(stripeAccountId)
                .ifPresent(a -> a.sync(charges, payouts, details, restricted));
    }

    @Transactional(readOnly = true)
    public Optional<CreatorPayoutAccount> accountOf(UUID creatorId) {
        return accounts.findByCreatorId(creatorId);
    }

    @Transactional(readOnly = true)
    public boolean isPayable(UUID creatorId) {
        return payableOf(Set.of(creatorId)).contains(creatorId);
    }

    /** Parmi ces créateurs, ceux qui peuvent être invités (tous si la règle est désactivée). */
    @Transactional(readOnly = true)
    public Set<UUID> payableOf(Collection<UUID> creatorIds) {
        if (creatorIds.isEmpty()) {
            return Set.of();
        }
        if (!requirePayoutAccount()) {
            return new HashSet<>(creatorIds);
        }
        Set<UUID> payable = new HashSet<>(accounts.findPayableCreatorIds(creatorIds));
        payable.addAll(accounts.findWalletModeCreatorIds(creatorIds)); // portefeuille : payé sans compte Stripe
        return payable;
    }

    private boolean requirePayoutAccount() {
        return !"false".equalsIgnoreCase(settings.find("require_payout_account").orElse("true").trim());
    }

    private Creator creatorOf(UUID userId) {
        return creators.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("creator profile", userId));
    }

    private static PayoutAccountView toView(CreatorPayoutAccount a) {
        return new PayoutAccountView(a.getOnboardingStatus(), a.isChargesEnabled(), a.isPayoutsEnabled(), a.isDetailsSubmitted());
    }
}
