package com.yougc.service;

import com.yougc.enums.PaymentProvider;

import java.time.Instant;
import java.util.Map;

/**
 * Ce que la plateforme demande à une passerelle de paiement : encaisser, annuler, rembourser, virer à un créateur et
 * gérer son compte de versement. Les services métier ne connaissent que cette interface ; un nouvel adaptateur
 * (Konnect, Flouci…) l'implémente sans toucher au séquestre, au grand livre ni aux commissions.
 *
 * <p>Règles communes à tout adaptateur :
 * <ul>
 *   <li>les montants sont en <b>unités mineures</b> de la devise (centimes, millimes) : {@code Cents.of(...)} ;</li>
 *   <li>chaque écriture porte une clé d'idempotence : la rejouer ne crée jamais un 2e paiement, virement ou remboursement ;</li>
 *   <li>les statuts sont normalisés par l'adaptateur : paiement {@code succeeded}/{@code canceled}/autre, remboursement
 *       {@code succeeded}/{@code pending}/{@code failed} ;</li>
 *   <li>une panne (réseau, 5xx) lève {@code PAYMENT_PROVIDER_UNAVAILABLE}, un refus {@code PAYMENT_PROVIDER_REJECTED}.</li>
 * </ul>
 * Les notifications entrantes (webhooks) sont propres à chaque passerelle : son contrôleur vérifie la signature puis
 * appelle {@code PaymentService.onPaymentSucceeded/onPaymentCanceled} et {@code PayoutAccountService.onAccountUpdated}.
 */
public interface PaymentGateway {

    /** Passerelle portée par cet adaptateur. */
    PaymentProvider provider();

    /** Ouvre un encaissement ; le client le confirme (carte, redirection…) avec {@link PaymentSession#clientSecret()}. */
    PaymentSession createPayment(long amountMinor, String currency, String group, Map<String, String> metadata,
                                 String idempotencyKey);

    PaymentSession retrievePayment(String externalPaymentId);

    PaymentSession cancelPayment(String externalPaymentId, String idempotencyKey);

    /** Vire des fonds de la plateforme vers le compte de versement d'un créateur (libération du séquestre). */
    TransferData createTransfer(long amountMinor, String currency, String destinationAccount, String group,
                                Map<String, String> metadata, String idempotencyKey);

    RefundData refund(String externalPaymentId, long amountMinor, Map<String, String> metadata, String idempotencyKey);

    PayoutAccountData createPayoutAccount(String email, String country, Map<String, String> metadata,
                                          String idempotencyKey);

    PayoutAccountData retrievePayoutAccount(String accountId);

    /** Lien (à ouvrir dans le navigateur) pour finir l'ouverture du compte de versement. */
    OnboardingLinkData createOnboardingLink(String accountId, String refreshUrl, String returnUrl);

    record PaymentSession(String id, String clientSecret, String status, long amount) {
    }

    record TransferData(String id, long amount) {
    }

    record RefundData(String id, String status) {
    }

    record PayoutAccountData(String id, boolean chargesEnabled, boolean payoutsEnabled, boolean detailsSubmitted,
                             boolean restricted) {
    }

    record OnboardingLinkData(String url, Instant expiresAt) {
    }
}
