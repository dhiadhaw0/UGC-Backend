package com.yougc.dto;

import com.yougc.enums.PayoutMode;
import com.yougc.enums.WalletEntryKind;
import com.yougc.enums.WithdrawalStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Portefeuille du créateur et file de retraits de l'admin. Tous les montants sont ceux du serveur. */
public final class WalletDtos {

    private WalletDtos() {
    }

    /**
     * Solde dans UNE devise.
     *
     * @param available montant que le créateur peut demander en retrait
     * @param pending   montant d'une demande de retrait ouverte (déjà retiré de {@code available})
     */
    public record WalletBalance(String currency, BigDecimal available, BigDecimal pending) {
    }

    /** Compte bancaire enregistré : seuls les 4 derniers caractères sont relus, jamais le numéro complet. */
    public record WalletBankAccountView(String holderName, String bankName, String accountLast4) {
    }

    /**
     * @param stripeReady     le compte Stripe du créateur peut recevoir des virements (utile pour revenir au mode STRIPE)
     * @param minWithdrawal   montant minimum d'une demande de retrait (0 = aucun)
     * @param openWithdrawal  la demande ouverte, s'il y en a une (une seule à la fois)
     */
    public record WalletView(PayoutMode payoutMode, boolean stripeReady, BigDecimal minWithdrawal,
                             List<WalletBalance> balances, WalletBankAccountView bankAccount,
                             WithdrawalView openWithdrawal) {
    }

    public record PayoutModeRequest(@NotNull PayoutMode mode) {
    }

    public record WalletBankAccountRequest(@NotBlank @Size(max = 120) String holderName,
                                           @Size(max = 120) String bankName,
                                           @NotBlank @Size(min = 8, max = 40) String accountNumber) {
    }

    /** {@code currency} absente = devise de la plateforme. */
    public record WithdrawalCreateRequest(@NotNull @DecimalMin(value = "0.001") BigDecimal amount, @Size(max = 3) String currency) {
    }

    /** Une écriture du registre : positive (crédit d'une part libérée, retour) ou négative (retenue d'un retrait). */
    public record WalletEntryView(UUID id, WalletEntryKind kind, BigDecimal amount, String currency, String description,
                                  UUID withdrawalId, Instant createdAt) {
    }

    /**
     * Une demande de retrait. {@code accountNumber} (RIB/IBAN en clair) n'est renseigné que pour l'admin, qui en a besoin
     * pour faire le virement ; le créateur ne voit que {@code accountLast4}.
     */
    public record WithdrawalView(UUID id, UUID creatorId, String creatorName, BigDecimal amount, String currency,
                                 WithdrawalStatus status, String holderName, String bankName, String accountLast4,
                                 String accountNumber, String reference, String adminNote, Instant createdAt,
                                 Instant decidedAt) {
    }

    public record WithdrawalPaidRequest(@NotBlank @Size(max = 100) String reference, @Size(max = 500) String note) {
    }

    public record WithdrawalRejectRequest(@NotBlank @Size(max = 500) String reason) {
    }
}
