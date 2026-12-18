package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.WalletDtos.PayoutModeRequest;
import com.yougc.dto.WalletDtos.WalletBalance;
import com.yougc.dto.WalletDtos.WalletBankAccountRequest;
import com.yougc.dto.WalletDtos.WalletBankAccountView;
import com.yougc.dto.WalletDtos.WalletEntryView;
import com.yougc.dto.WalletDtos.WalletView;
import com.yougc.dto.WalletDtos.WithdrawalCreateRequest;
import com.yougc.dto.WalletDtos.WithdrawalPaidRequest;
import com.yougc.dto.WalletDtos.WithdrawalRejectRequest;
import com.yougc.dto.WalletDtos.WithdrawalView;
import com.yougc.enums.NotificationType;
import com.yougc.enums.PayoutMode;
import com.yougc.enums.WalletEntryKind;
import com.yougc.enums.WithdrawalStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.util.AesGcmCipher;
import com.yougc.util.Currencies;
import com.yougc.util.CsvReport;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Portefeuille du créateur (E3). Un créateur choisit son mode de versement : {@code STRIPE} (transfert automatique à la
 * libération, comme avant) ou {@code WALLET} (la part nette est créditée ici). Du solde, il demande un <b>retrait</b> :
 * le montant est retenu aussitôt, l'admin fait le virement bancaire <b>à la main</b> puis le marque « payé » avec une
 * référence, ou le refuse (le solde est alors rendu). Une seule demande ouverte à la fois.
 *
 * <p>Le solde est un registre append-only ({@code wallet_entries}) : on le lit en additionnant, jamais en le modifiant.
 * Créditer deux fois la même part est impossible (index unique). Le numéro de compte est chiffré (AES-GCM) ; le
 * créateur ne relit que ses 4 derniers caractères.
 *
 * <p><b>Garde des fonds</b> : tant que l'argent est dans le portefeuille, la plateforme le détient pour le créateur ;
 * le cadre juridique de cette garde est à faire valider (voir {@code docs/RESTE_A_FAIRE.md}).
 */
@Service
public class WalletService {

    private static final Pattern ACCOUNT = Pattern.compile("[A-Z0-9]{8,34}");

    private final JdbcClient jdbc;
    private final PlatformSettingsService settings;
    private final AesGcmCipher cipher;
    private final AuditService audit;
    private final NotificationService notifications;
    private final IdempotencyService idempotency;
    private final PayoutAccountService payouts;

    public WalletService(JdbcClient jdbc, PlatformSettingsService settings, AesGcmCipher cipher, AuditService audit,
                         NotificationService notifications, IdempotencyService idempotency, PayoutAccountService payouts) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.cipher = cipher;
        this.audit = audit;
        this.notifications = notifications;
        this.idempotency = idempotency;
        this.payouts = payouts;
    }

    // ------------------------------------------------------------------ utilisé par le séquestre

    @Transactional(readOnly = true)
    public boolean isWalletMode(UUID creatorId) {
        return jdbc.sql("SELECT payout_mode FROM creators WHERE id = :id").param("id", creatorId)
                .query(String.class).optional().map(PayoutMode.WALLET.name()::equals).orElse(false);
    }

    /**
     * Crédite la part nette d'un créateur à la libération. Idempotent : une même part ne crédite jamais deux fois
     * (index unique + {@code ON CONFLICT DO NOTHING}).
     */
    @Transactional
    public void credit(UUID creatorId, UUID splitId, BigDecimal net, String currency, String description) {
        if (net.signum() <= 0) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO wallet_entries (creator_id, kind, amount, currency, split_id, description)
                        VALUES (:creator, 'CREDIT_RELEASE', :amount, :currency, :split, :description)
                        ON CONFLICT (split_id, creator_id) WHERE kind = 'CREDIT_RELEASE' DO NOTHING""")
                .param("creator", creatorId).param("amount", net).param("currency", currency).param("split", splitId)
                .param("description", description).update();
    }

    // ------------------------------------------------------------------ lecture (créateur)

    @Transactional(readOnly = true)
    public WalletView me(Actor actor) {
        UUID creatorId = creatorOf(actor);
        return view(creatorId);
    }

    private WalletView view(UUID creatorId) {
        PayoutMode mode = PayoutMode.valueOf(jdbc.sql("SELECT payout_mode FROM creators WHERE id = :id")
                .param("id", creatorId).query(String.class).single());
        Map<String, BigDecimal> available = new LinkedHashMap<>();
        jdbc.sql("SELECT currency, SUM(amount) AS total FROM wallet_entries WHERE creator_id = :id GROUP BY currency ORDER BY currency")
                .param("id", creatorId).query((rs, i) -> {
                    available.put(rs.getString("currency").trim(), rs.getBigDecimal("total"));
                    return null;
                }).list();
        Map<String, BigDecimal> pending = new LinkedHashMap<>();
        jdbc.sql("SELECT currency, SUM(amount) AS total FROM withdrawal_requests WHERE creator_id = :id AND status = 'REQUESTED' GROUP BY currency")
                .param("id", creatorId).query((rs, i) -> {
                    pending.put(rs.getString("currency").trim(), rs.getBigDecimal("total"));
                    return null;
                }).list();
        List<WalletBalance> balances = new ArrayList<>();
        for (String currency : union(available, pending)) {
            balances.add(new WalletBalance(currency, available.getOrDefault(currency, BigDecimal.ZERO),
                    pending.getOrDefault(currency, BigDecimal.ZERO)));
        }
        WalletBankAccountView bank = jdbc.sql("SELECT holder_name, bank_name, account_last4 FROM wallet_bank_accounts WHERE creator_id = :id")
                .param("id", creatorId).query((rs, i) -> new WalletBankAccountView(rs.getString("holder_name"),
                        rs.getString("bank_name"), rs.getString("account_last4"))).optional().orElse(null);
        WithdrawalView open = jdbc.sql(WITHDRAWAL_SELECT + " WHERE w.creator_id = :id AND w.status = 'REQUESTED'")
                .param("id", creatorId).query((rs, i) -> mapWithdrawal(rs, false)).optional().orElse(null);
        boolean stripeReady = payouts.accountOf(creatorId).map(a -> a.isPayoutsEnabled()).orElse(false);
        return new WalletView(mode, stripeReady, minWithdrawal(), balances, bank, open);
    }

    private static List<String> union(Map<String, BigDecimal> a, Map<String, BigDecimal> b) {
        List<String> out = new ArrayList<>(a.keySet());
        b.keySet().stream().filter(k -> !out.contains(k)).forEach(out::add);
        return out;
    }

    @Transactional(readOnly = true)
    public PageResponse<WalletEntryView> entries(Actor actor, Pageable pageable) {
        UUID creatorId = creatorOf(actor);
        long total = jdbc.sql("SELECT count(*) FROM wallet_entries WHERE creator_id = :id").param("id", creatorId)
                .query(Long.class).single();
        List<WalletEntryView> content = jdbc.sql("""
                        SELECT id, kind, amount, currency, description, withdrawal_id, created_at FROM wallet_entries
                        WHERE creator_id = :id ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("id", creatorId).param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query((rs, i) -> new WalletEntryView(rs.getObject("id", UUID.class),
                        WalletEntryKind.valueOf(rs.getString("kind")), rs.getBigDecimal("amount"),
                        rs.getString("currency").trim(), rs.getString("description"),
                        rs.getObject("withdrawal_id", UUID.class), rs.getTimestamp("created_at").toInstant())).list();
        return page(content, pageable, total);
    }

    // ------------------------------------------------------------------ mode de versement et compte bancaire

    @Transactional
    public WalletView setPayoutMode(Actor actor, PayoutModeRequest request) {
        UUID creatorId = creatorOf(actor);
        if (request.mode() == PayoutMode.STRIPE
                && !payouts.accountOf(creatorId).map(a -> a.isPayoutsEnabled()).orElse(false)) {
            throw new BusinessRuleException("STRIPE_ACCOUNT_NOT_READY",
                    "Finish the Stripe payout onboarding before choosing automatic transfers");
        }
        jdbc.sql("UPDATE creators SET payout_mode = :mode WHERE id = :id").param("mode", request.mode().name())
                .param("id", creatorId).update();
        return view(creatorId);
    }

    @Transactional
    public WalletView saveBankAccount(Actor actor, WalletBankAccountRequest request) {
        UUID creatorId = creatorOf(actor);
        String number = request.accountNumber().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (!ACCOUNT.matcher(number).matches()) {
            throw new BusinessRuleException("BANK_ACCOUNT_INVALID", "The account number (RIB or IBAN) is not valid");
        }
        jdbc.sql("""
                        INSERT INTO wallet_bank_accounts (creator_id, holder_name, bank_name, account_encrypted, account_last4)
                        VALUES (:id, :holder, :bank, :enc, :last4)
                        ON CONFLICT (creator_id) DO UPDATE SET holder_name = EXCLUDED.holder_name, bank_name = EXCLUDED.bank_name,
                            account_encrypted = EXCLUDED.account_encrypted, account_last4 = EXCLUDED.account_last4, updated_at = now()""")
                .param("id", creatorId).param("holder", request.holderName().trim())
                .param("bank", blankToNull(request.bankName())).param("enc", cipher.encrypt(number))
                .param("last4", number.substring(number.length() - 4)).update();
        return view(creatorId);
    }

    // ------------------------------------------------------------------ retraits (créateur)

    /** Demande un retrait : le montant est retenu aussitôt. Clé d'idempotence obligatoire. */
    @Transactional
    public WithdrawalView requestWithdrawal(Actor actor, WithdrawalCreateRequest request, String idempotencyKey) {
        UUID creatorId = creatorOf(actor);
        String currency = Currencies.requestedOrPlatform(request.currency());
        BigDecimal amount = Currencies.checkedAmount(request.amount(), currency);
        return idempotency.execute(actor.userId(), "wallet.withdraw", idempotencyKey,
                IdempotencyService.hashOf(creatorId, amount.toPlainString(), currency), WithdrawalView.class,
                () -> doRequest(creatorId, amount, currency));
    }

    private WithdrawalView doRequest(UUID creatorId, BigDecimal amount, String currency) {
        lockCreator(creatorId);
        BigDecimal minimum = minWithdrawal();
        if (amount.compareTo(minimum) < 0) {
            throw new BusinessRuleException("WITHDRAWAL_BELOW_MINIMUM",
                    "The minimum withdrawal is " + minimum.toPlainString() + " " + currency);
        }
        boolean open = jdbc.sql("SELECT EXISTS (SELECT 1 FROM withdrawal_requests WHERE creator_id = :id AND status = 'REQUESTED')")
                .param("id", creatorId).query(Boolean.class).single();
        if (open) {
            throw new ConflictException("WITHDRAWAL_ALREADY_OPEN", "A withdrawal request is already waiting for the administrator");
        }
        var bank = jdbc.sql("SELECT holder_name, bank_name, account_encrypted, account_last4 FROM wallet_bank_accounts WHERE creator_id = :id")
                .param("id", creatorId).query((rs, i) -> new String[]{rs.getString("holder_name"), rs.getString("bank_name"),
                        rs.getString("account_encrypted"), rs.getString("account_last4")}).optional()
                .orElseThrow(() -> new BusinessRuleException("BANK_ACCOUNT_REQUIRED", "Enter your bank account before withdrawing"));
        BigDecimal balance = jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM wallet_entries WHERE creator_id = :id AND currency = :c")
                .param("id", creatorId).param("c", currency).query(BigDecimal.class).single();
        if (amount.compareTo(balance) > 0) {
            throw new BusinessRuleException("INSUFFICIENT_BALANCE", "The balance is " + balance.toPlainString() + " " + currency);
        }
        UUID id = jdbc.sql("""
                        INSERT INTO withdrawal_requests (creator_id, amount, currency, holder_name, bank_name, account_encrypted, account_last4)
                        VALUES (:creator, :amount, :currency, :holder, :bank, :enc, :last4) RETURNING id""")
                .param("creator", creatorId).param("amount", amount).param("currency", currency).param("holder", bank[0])
                .param("bank", bank[1]).param("enc", bank[2]).param("last4", bank[3]).query(UUID.class).single();
        jdbc.sql("""
                        INSERT INTO wallet_entries (creator_id, kind, amount, currency, withdrawal_id, description)
                        VALUES (:creator, 'WITHDRAWAL_HOLD', :amount, :currency, :withdrawal, 'Withdrawal request')""")
                .param("creator", creatorId).param("amount", amount.negate()).param("currency", currency)
                .param("withdrawal", id).update();
        notifyFinanceAdmins(id, amount, currency);
        return withdrawal(id, false);
    }

    /** Prévient les administrateurs qui traitent les retraits (SUPER, FINANCE ; pas de rôle enregistré = SUPER). */
    private void notifyFinanceAdmins(UUID withdrawalId, BigDecimal amount, String currency) {
        List<UUID> admins = jdbc.sql("""
                        SELECT id FROM users
                        WHERE user_type = 'ADMIN' AND status = 'ACTIVE' AND (admin_role IS NULL OR admin_role IN ('SUPER', 'FINANCE'))""")
                .query(UUID.class).list();
        String detail = amount.toPlainString() + " " + currency;
        for (UUID admin : admins) {
            notifications.notify(admin, NotificationType.WITHDRAWAL_REQUESTED, detail, Map.of("withdrawalId", withdrawalId.toString()));
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<WithdrawalView> myWithdrawals(Actor actor, Pageable pageable) {
        UUID creatorId = creatorOf(actor);
        long total = jdbc.sql("SELECT count(*) FROM withdrawal_requests WHERE creator_id = :id").param("id", creatorId)
                .query(Long.class).single();
        List<WithdrawalView> content = jdbc.sql(WITHDRAWAL_SELECT + " WHERE w.creator_id = :id ORDER BY w.created_at DESC, w.id LIMIT :limit OFFSET :offset")
                .param("id", creatorId).param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query((rs, i) -> mapWithdrawal(rs, false)).list();
        return page(content, pageable, total);
    }

    /** Le créateur retire sa demande tant que l'admin ne l'a pas traitée : le montant lui est rendu. */
    @Transactional
    public WithdrawalView cancel(Actor actor, UUID withdrawalId) {
        UUID creatorId = creatorOf(actor);
        lockCreator(creatorId);
        WithdrawalRow row = lockedRow(withdrawalId);
        if (!row.creatorId().equals(creatorId)) {
            throw new ResourceNotFoundException("withdrawal request", withdrawalId);
        }
        requireOpen(row);
        close(row, WithdrawalStatus.CANCELLED, null, null, null);
        giveBack(row);
        return withdrawal(withdrawalId, false);
    }

    // ------------------------------------------------------------------ retraits (admin)

    @Transactional(readOnly = true)
    public PageResponse<WithdrawalView> adminList(Actor actor, WithdrawalStatus status, Pageable pageable) {
        requireAdmin(actor);
        String where = status == null ? "" : " WHERE w.status = :status";
        var count = jdbc.sql("SELECT count(*) FROM withdrawal_requests w" + where);
        var list = jdbc.sql(WITHDRAWAL_SELECT + where + " ORDER BY (w.status = 'REQUESTED') DESC, w.created_at DESC, w.id LIMIT :limit OFFSET :offset");
        if (status != null) {
            count.param("status", status.name());
            list.param("status", status.name());
        }
        long total = count.query(Long.class).single();
        List<WithdrawalView> content = list.param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query((rs, i) -> mapWithdrawal(rs, true)).list();
        return page(content, pageable, total);
    }

    /** Nombre maximal de lignes d'un export (au-delà, filtrer par statut). */
    static final int EXPORT_LIMIT = 5000;

    /**
     * Export CSV des retraits pour la comptabilité. Le numéro de compte n'y figure <b>jamais</b> en clair (4 derniers
     * caractères seulement) : un fichier téléchargé circule, la file d'administration est le seul endroit qui le montre.
     */
    @Transactional(readOnly = true)
    public byte[] adminExportCsv(Actor actor, WithdrawalStatus status) {
        requireAdmin(actor);
        String where = status == null ? "" : " WHERE w.status = :status";
        var list = jdbc.sql(WITHDRAWAL_SELECT + where + " ORDER BY w.created_at, w.id LIMIT :limit");
        if (status != null) {
            list.param("status", status.name());
        }
        List<WithdrawalView> rows = list.param("limit", EXPORT_LIMIT).query((rs, i) -> mapWithdrawal(rs, false)).list();
        CsvReport csv = new CsvReport();
        csv.row(List.of("id", "createdAt", "decidedAt", "status", "creator", "amount", "currency", "holder", "bank", "accountLast4",
                "reference", "note"));
        for (WithdrawalView w : rows) {
            csv.row(List.of(w.id().toString(), CsvReport.number(w.createdAt()), CsvReport.number(w.decidedAt()), w.status().name(),
                    CsvReport.number(w.creatorName()), CsvReport.number(w.amount()), w.currency(), CsvReport.number(w.holderName()),
                    CsvReport.number(w.bankName()), CsvReport.number(w.accountLast4()), CsvReport.number(w.reference()),
                    CsvReport.number(w.adminNote())));
        }
        return csv.bytes();
    }

    /** Le virement a été fait hors plateforme : la référence (obligatoire) permet de le retrouver au relevé bancaire. */
    @Transactional
    public WithdrawalView markPaid(Actor actor, UUID withdrawalId, WithdrawalPaidRequest request) {
        requireAdmin(actor);
        WithdrawalRow row = lockedForAdmin(withdrawalId);
        requireOpen(row);
        close(row, WithdrawalStatus.PAID, actor.userId(), request.reference().trim(), blankToNull(request.note()));
        audit.record(actor.userId(), "WITHDRAWAL_PAID", "WithdrawalRequest", withdrawalId, Map.of("status", "REQUESTED"),
                Map.of("status", "PAID", "amount", row.amount().toPlainString(), "currency", row.currency()));
        notifyCreator(row.creatorId(), NotificationType.WITHDRAWAL_PAID, row.amount().toPlainString() + " " + row.currency(), withdrawalId);
        return withdrawal(withdrawalId, true);
    }

    /** Refus : le montant retenu est rendu au solde, le motif est communiqué au créateur. */
    @Transactional
    public WithdrawalView reject(Actor actor, UUID withdrawalId, WithdrawalRejectRequest request) {
        requireAdmin(actor);
        WithdrawalRow row = lockedForAdmin(withdrawalId);
        requireOpen(row);
        String reason = request.reason().trim();
        close(row, WithdrawalStatus.REJECTED, actor.userId(), null, reason);
        giveBack(row);
        audit.record(actor.userId(), "WITHDRAWAL_REJECTED", "WithdrawalRequest", withdrawalId, Map.of("status", "REQUESTED"),
                Map.of("status", "REJECTED", "reason", reason));
        notifyCreator(row.creatorId(), NotificationType.WITHDRAWAL_REJECTED, reason, withdrawalId);
        return withdrawal(withdrawalId, true);
    }

    // ------------------------------------------------------------------ réglages

    /** Contrôle des réglages du portefeuille et des pourboires (appelé par l'admin avant d'écrire). */
    public void validateSetting(String key, String value) {
        switch (key) {
            case PlatformSettingsService.Keys.WALLET_MIN_WITHDRAWAL -> {
                if (parse(key, value).signum() < 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be 0 or more");
                }
            }
            case PlatformSettingsService.Keys.GRATUITY_COMMISSION_PERCENT -> {
                BigDecimal p = parse(key, value);
                if (p.signum() < 0 || p.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be between 0 and 100");
                }
            }
            default -> {
            }
        }
    }

    private static BigDecimal parse(String key, String value) {
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", key + " must be a number");
        }
    }

    // ------------------------------------------------------------------ interne

    private record WithdrawalRow(UUID id, UUID creatorId, BigDecimal amount, String currency, WithdrawalStatus status) {
    }

    private static final String WITHDRAWAL_SELECT = """
            SELECT w.id, w.creator_id, c.display_name, w.amount, w.currency, w.status, w.holder_name, w.bank_name,
                   w.account_encrypted, w.account_last4, w.reference, w.admin_note, w.created_at, w.decided_at
            FROM withdrawal_requests w JOIN creators c ON c.id = w.creator_id""";

    private WithdrawalView mapWithdrawal(ResultSet rs, boolean withAccountNumber) throws SQLException {
        return new WithdrawalView(rs.getObject("id", UUID.class), rs.getObject("creator_id", UUID.class),
                rs.getString("display_name"), rs.getBigDecimal("amount"), rs.getString("currency").trim(),
                WithdrawalStatus.valueOf(rs.getString("status")), rs.getString("holder_name"), rs.getString("bank_name"),
                rs.getString("account_last4"),
                withAccountNumber ? cipher.decrypt(rs.getString("account_encrypted")) : null,
                rs.getString("reference"), rs.getString("admin_note"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant());
    }

    private WithdrawalView withdrawal(UUID id, boolean withAccountNumber) {
        return jdbc.sql(WITHDRAWAL_SELECT + " WHERE w.id = :id").param("id", id)
                .query((rs, i) -> mapWithdrawal(rs, withAccountNumber)).single();
    }

    private WithdrawalRow lockedRow(UUID id) {
        return jdbc.sql("SELECT id, creator_id, amount, currency, status FROM withdrawal_requests WHERE id = :id FOR UPDATE")
                .param("id", id).query((rs, i) -> new WithdrawalRow(rs.getObject("id", UUID.class),
                        rs.getObject("creator_id", UUID.class), rs.getBigDecimal("amount"), rs.getString("currency").trim(),
                        WithdrawalStatus.valueOf(rs.getString("status")))).optional()
                .orElseThrow(() -> new ResourceNotFoundException("withdrawal request", id));
    }

    /** Verrou dans le même ordre que le créateur (créateur puis demande) : pas d'interblocage avec une annulation. */
    private WithdrawalRow lockedForAdmin(UUID id) {
        UUID creatorId = jdbc.sql("SELECT creator_id FROM withdrawal_requests WHERE id = :id").param("id", id)
                .query(UUID.class).optional().orElseThrow(() -> new ResourceNotFoundException("withdrawal request", id));
        lockCreator(creatorId);
        return lockedRow(id);
    }

    private static void requireOpen(WithdrawalRow row) {
        if (row.status() != WithdrawalStatus.REQUESTED) {
            throw new ConflictException("WITHDRAWAL_NOT_OPEN", "This withdrawal request is already " + row.status());
        }
    }

    private void close(WithdrawalRow row, WithdrawalStatus status, UUID adminId, String reference, String note) {
        jdbc.sql("""
                        UPDATE withdrawal_requests SET status = :status, reference = :reference, admin_note = :note,
                            decided_by = :admin, decided_at = now(), updated_at = now() WHERE id = :id""")
                .param("status", status.name()).param("reference", reference).param("note", note).param("admin", adminId)
                .param("id", row.id()).update();
    }

    private void giveBack(WithdrawalRow row) {
        jdbc.sql("""
                        INSERT INTO wallet_entries (creator_id, kind, amount, currency, withdrawal_id, description)
                        VALUES (:creator, 'WITHDRAWAL_RETURN', :amount, :currency, :withdrawal, 'Withdrawal returned to the balance')""")
                .param("creator", row.creatorId()).param("amount", row.amount()).param("currency", row.currency())
                .param("withdrawal", row.id()).update();
    }

    private void notifyCreator(UUID creatorId, NotificationType type, String detail, UUID withdrawalId) {
        UUID userId = jdbc.sql("SELECT user_id FROM creators WHERE id = :id").param("id", creatorId).query(UUID.class).single();
        notifications.notify(userId, type, detail, Map.of("withdrawalId", withdrawalId.toString()));
    }

    private BigDecimal minWithdrawal() {
        return settings.find(PlatformSettingsService.Keys.WALLET_MIN_WITHDRAWAL).map(v -> new BigDecimal(v.trim())).orElse(BigDecimal.ZERO);
    }

    private void lockCreator(UUID creatorId) {
        jdbc.sql("SELECT id FROM creators WHERE id = :id FOR UPDATE").param("id", creatorId).query(UUID.class).optional();
    }

    private UUID creatorOf(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a creator has a wallet");
        }
        return jdbc.sql("SELECT id FROM creators WHERE user_id = :user AND deleted_at IS NULL").param("user", actor.userId())
                .query(UUID.class).optional().orElseThrow(() -> new ResourceNotFoundException("creator profile", actor.userId()));
    }

    private static void requireAdmin(Actor actor) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator can handle withdrawals");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static <T> PageResponse<T> page(List<T> content, Pageable pageable, long total) {
        int pages = (int) Math.ceil(total / (double) pageable.getPageSize());
        return new PageResponse<>(content, pageable.getPageNumber(), pageable.getPageSize(), total, pages);
    }
}
