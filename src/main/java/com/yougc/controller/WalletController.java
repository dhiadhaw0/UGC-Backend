package com.yougc.controller;

import com.yougc.dto.PageResponse;
import com.yougc.dto.WalletDtos.PayoutModeRequest;
import com.yougc.dto.WalletDtos.WalletBankAccountRequest;
import com.yougc.dto.WalletDtos.WalletEntryView;
import com.yougc.dto.WalletDtos.WalletView;
import com.yougc.dto.WalletDtos.WithdrawalCreateRequest;
import com.yougc.dto.WalletDtos.WithdrawalPaidRequest;
import com.yougc.dto.WalletDtos.WithdrawalRejectRequest;
import com.yougc.dto.WalletDtos.WithdrawalView;
import com.yougc.enums.WithdrawalStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Wallet", description = "Portefeuille du créateur, retraits et file de retraits de l'admin")
public class WalletController {

    private final WalletService wallet;

    public WalletController(WalletService wallet) {
        this.wallet = wallet;
    }

    @GetMapping("/creators/me/wallet")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mon portefeuille : mode de versement, soldes par devise, compte bancaire (4 derniers caractères), retrait ouvert")
    public WalletView myWallet() {
        return wallet.me(CurrentUser.actor());
    }

    @GetMapping("/creators/me/wallet/entries")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Le registre de mon solde (crédits, retraits retenus et rendus), du plus récent au plus ancien")
    public PageResponse<WalletEntryView> walletEntries(@ParameterObject Pageable pageable) {
        return wallet.entries(CurrentUser.actor(), pageable);
    }

    @PutMapping("/creators/me/wallet/payout-mode")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Choisit STRIPE (transfert automatique, exige un compte prêt) ou WALLET (portefeuille + retrait manuel)")
    public WalletView setPayoutMode(@Valid @RequestBody PayoutModeRequest request) {
        return wallet.setPayoutMode(CurrentUser.actor(), request);
    }

    @PutMapping("/creators/me/wallet/bank-account")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Enregistre mon compte bancaire (RIB ou IBAN, chiffré ; seuls les 4 derniers caractères sont relus)")
    public WalletView saveWalletBankAccount(@Valid @RequestBody WalletBankAccountRequest request) {
        return wallet.saveBankAccount(CurrentUser.actor(), request);
    }

    @PostMapping("/creators/me/wallet/withdrawals")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Demande un retrait (une seule demande ouverte à la fois ; le montant est retenu aussitôt) — Idempotency-Key obligatoire")
    public WithdrawalView requestWithdrawal(@Valid @RequestBody WithdrawalCreateRequest request,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return wallet.requestWithdrawal(CurrentUser.actor(), request, idempotencyKey);
    }

    @GetMapping("/creators/me/wallet/withdrawals")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Mes demandes de retrait, de la plus récente à la plus ancienne")
    public PageResponse<WithdrawalView> myWithdrawals(@ParameterObject Pageable pageable) {
        return wallet.myWithdrawals(CurrentUser.actor(), pageable);
    }

    @PostMapping("/creators/me/wallet/withdrawals/{withdrawalId}/cancel")
    @PreAuthorize("hasRole('CREATOR')")
    @Operation(summary = "Retire ma demande tant qu'elle n'est pas traitée : le montant revient sur mon solde")
    public WithdrawalView cancelWithdrawal(@PathVariable UUID withdrawalId) {
        return wallet.cancel(CurrentUser.actor(), withdrawalId);
    }

    @GetMapping("/admin/withdrawals")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "File des retraits (les demandes ouvertes d'abord) avec le compte bancaire en clair pour faire le virement")
    public PageResponse<WithdrawalView> adminWithdrawals(@RequestParam(required = false) WithdrawalStatus status,
                                                         @ParameterObject Pageable pageable) {
        return wallet.adminList(CurrentUser.actor(), status, pageable);
    }

    @GetMapping("/admin/withdrawals/export")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Export CSV des retraits (au plus 5 000 lignes, filtre status facultatif) ; le numéro de compte n'y figure qu'en 4 derniers caractères")
    public ResponseEntity<byte[]> exportWithdrawals(@RequestParam(required = false) WithdrawalStatus status) {
        byte[] csv = wallet.adminExportCsv(CurrentUser.actor(), status);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("withdrawals.csv").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv);
    }

    @PostMapping("/admin/withdrawals/{withdrawalId}/paid")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Le virement a été fait : le marque payé avec sa référence bancaire (audité)")
    public WithdrawalView markWithdrawalPaid(@PathVariable UUID withdrawalId, @Valid @RequestBody WithdrawalPaidRequest request) {
        return wallet.markPaid(CurrentUser.actor(), withdrawalId, request);
    }

    @PostMapping("/admin/withdrawals/{withdrawalId}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Refuse le retrait : le montant retourne au solde du créateur, qui reçoit le motif (audité)")
    public WithdrawalView rejectWithdrawal(@PathVariable UUID withdrawalId, @Valid @RequestBody WithdrawalRejectRequest request) {
        return wallet.reject(CurrentUser.actor(), withdrawalId, request);
    }
}
