package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.InvoiceDtos.BillingProfileRequest;
import com.yougc.dto.InvoiceDtos.BillingProfileView;
import com.yougc.dto.InvoiceDtos.InvoiceView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Creator;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.entity.SplitPayout;
import com.yougc.enums.InvoiceKind;
import com.yougc.enums.SplitStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.repository.SplitPayoutRepository;
import com.yougc.util.Currencies;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Factures de commission et relevés de paiement. La commission est retenue sur la part du créateur à la libération :
 * la plateforme facture donc sa commission AU CRÉATEUR. Le montant retenu est traité comme un TTC (la TVA en est
 * extraite) : <b>aucun flux d'argent ne change</b>, ce service ne fait que documenter ce que {@code EscrowService}
 * a déjà fait. Une émission ne doit jamais bloquer ni annuler une libération : elle se fait après coup
 * ({@link com.yougc.listener.InvoiceListener}) et un job rattrape les oublis.
 */
@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);
    private static final ZoneId TUNIS = ZoneId.of("Africa/Tunis");

    private record Payee(UUID creatorId, BigDecimal gross, BigDecimal fee, BigDecimal withholding,
                         BigDecimal withholdingPercent) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettingsService settings;
    private final PaymentSplitRepository splits;
    private final PaymentRepository payments;
    private final SplitPayoutRepository payouts;
    private final CreatorRepository creators;
    private final Clock clock;

    public InvoiceService(JdbcClient jdbc, PlatformSettingsService settings, PaymentSplitRepository splits,
                          PaymentRepository payments, SplitPayoutRepository payouts, CreatorRepository creators,
                          Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.splits = splits;
        this.payments = payments;
        this.payouts = payouts;
        this.creators = creators;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ calcul (pur, testé)

    /** HT = TTC / (1 + taux), arrondi à la précision de la devise ; TVA = TTC − HT (la somme reste exacte). */
    static BigDecimal excludingVat(BigDecimal ttc, BigDecimal vatPercent, String currency) {
        BigDecimal divisor = BigDecimal.ONE.add(vatPercent.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        return ttc.divide(divisor, Currencies.decimals(currency), RoundingMode.HALF_UP);
    }

    static String format(InvoiceKind kind, int year, int number) {
        String prefix = switch (kind) {
            case COMMISSION_INVOICE -> "FA-";
            case PAYOUT_STATEMENT -> "RV-";
            case WITHHOLDING_CERTIFICATE -> "CR-";
        };
        return prefix + year + "-" + String.format(Locale.ROOT, "%06d", number);
    }

    // ------------------------------------------------------------------ émission

    public boolean enabled() {
        return settings.find(PlatformSettingsService.Keys.INVOICING_ENABLED).map(v -> "true".equalsIgnoreCase(v.trim())).orElse(false);
    }

    /**
     * Émet les documents d'une part libérée (un relevé par bénéficiaire, plus une facture si une commission a été
     * retenue). Idempotent : rejouer ne crée rien de plus. Renvoie le nombre de documents émis.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public int issueForSplit(UUID splitId) {
        if (!enabled()) {
            return 0;
        }
        // Verrou sur la part : l'écouteur et le job de rattrapage ne peuvent pas émettre en double.
        jdbc.sql("SELECT id FROM payment_splits WHERE id = :id FOR UPDATE").param("id", splitId).query(UUID.class).optional();
        PaymentSplit split = splits.findById(splitId).orElse(null);
        if (split == null || split.getStatus() != SplitStatus.RELEASED) {
            return 0;
        }
        Payment payment = payments.findById(split.getPaymentId()).orElseThrow();
        List<SplitPayout> shared = payouts.findByPaymentSplitId(splitId);
        List<Payee> payees = shared.isEmpty()
                ? List.of(new Payee(split.getCreatorId(), split.getAmount(), split.getPlatformFee(), split.getWithholdingAmount(),
                        split.getWithholdingPercent()))
                : shared.stream().map(p -> new Payee(p.getCreatorId(), p.getGross(), p.getPlatformFee(),
                        p.getWithholdingAmount(),
                        p.getWithholdingAmount().signum() > 0 ? split.getWithholdingPercent() : BigDecimal.ZERO)).toList();
        String issuerName = settings.getString(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME);
        String issuerTaxId = settings.getString(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID);
        BigDecimal vatPercent = settings.getDecimal(PlatformSettingsService.Keys.INVOICE_VAT_PERCENT);
        String description = describe(payment);
        int issued = 0;
        for (Payee payee : payees) {
            Creator creator = creators.findById(payee.creatorId()).orElseThrow();
            BillingProfileView profile = billingProfile(creator.getUserId()).orElse(null);
            String name = profile != null ? profile.legalName() : creator.getDisplayName();
            String taxId = profile != null ? profile.taxId() : null;
            String address = profile != null ? profile.address() : null;
            BigDecimal ttc = payee.fee();
            BigDecimal ht = excludingVat(ttc, vatPercent, payment.getCurrency());
            BigDecimal vat = ttc.subtract(ht);
            BigDecimal net = payee.gross().subtract(ttc).subtract(payee.withholding());
            for (InvoiceKind kind : InvoiceKind.values()) {
                if (kind == InvoiceKind.COMMISSION_INVOICE && ttc.signum() == 0) {
                    continue; // aucune commission retenue : rien à facturer
                }
                if (kind == InvoiceKind.WITHHOLDING_CERTIFICATE && payee.withholding().signum() == 0) {
                    continue; // aucune retenue à la source : pas de certificat
                }
                if (exists(splitId, payee.creatorId(), kind)) {
                    continue;
                }
                insert(kind, creator, payment, split, payee, ht, vat, vatPercent, ttc, net, description,
                        issuerName, issuerTaxId, name, taxId, address);
                issued++;
            }
        }
        return issued;
    }

    /** Parts libérées sans document (échec d'une émission, fonctionnalité activée après coup) : à rattraper par lots. */
    @Transactional(readOnly = true)
    public List<UUID> missingSplitIds(int limit) {
        if (!enabled()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT s.id FROM payment_splits s
                         WHERE s.status = 'RELEASED'
                           AND NOT EXISTS (SELECT 1 FROM invoices i WHERE i.split_id = s.id)
                         ORDER BY s.released_at NULLS LAST
                         LIMIT :limit
                        """).param("limit", limit).query(UUID.class).list();
    }

    /** Réservation citée sur le document : celle du paiement, ou celle d'un pourboire / bonus. */
    private UUID bookingOf(Payment payment) {
        if (payment.getGratuityId() == null) {
            return payment.getBookingId();
        }
        return jdbc.sql("SELECT booking_id FROM gratuities WHERE id = :id").param("id", payment.getGratuityId())
                .query(UUID.class).single();
    }

    private String describe(Payment payment) {
        if (payment.getGratuityId() != null) {
            return "Pourboire / bonus, reservation " + bookingOf(payment).toString().substring(0, 8);
        }
        if (payment.getBookingId() != null) {
            return "Reservation " + payment.getBookingId().toString().substring(0, 8);
        }
        String name = jdbc.sql("SELECT name FROM ugc_campaigns WHERE id = :id").param("id", payment.getUgcCampaignId())
                .query(String.class).optional().orElse(payment.getUgcCampaignId().toString().substring(0, 8));
        return "Campagne UGC " + name;
    }

    private boolean exists(UUID splitId, UUID creatorId, InvoiceKind kind) {
        return jdbc.sql("SELECT count(*) FROM invoices WHERE split_id = :s AND creator_id = :c AND kind = :k")
                .param("s", splitId).param("c", creatorId).param("k", kind.name()).query(Long.class).single() > 0;
    }

    /** Numéro suivant, sans trou : l'incrément est dans la transaction de l'émission (annulée, il disparaît avec elle). */
    private String nextNumber(InvoiceKind kind, int year) {
        int n = jdbc.sql("""
                        INSERT INTO invoice_sequences (kind, year, last_number) VALUES (:kind, :year, 1)
                        ON CONFLICT (kind, year) DO UPDATE SET last_number = invoice_sequences.last_number + 1
                        RETURNING last_number
                        """).param("kind", kind.name()).param("year", year).query(Integer.class).single();
        return format(kind, year, n);
    }

    private void insert(InvoiceKind kind, Creator creator, Payment payment, PaymentSplit split, Payee payee,
                        BigDecimal ht, BigDecimal vat, BigDecimal vatPercent, BigDecimal ttc, BigDecimal net,
                        String description, String issuerName, String issuerTaxId,
                        String recipientName, String recipientTaxId, String recipientAddress) {
        Instant now = clock.instant();
        int year = ZonedDateTime.ofInstant(now, TUNIS).getYear();
        jdbc.sql("""
                        INSERT INTO invoices (number, kind, recipient_user_id, creator_id, payment_id, split_id, booking_id,
                            ugc_campaign_id, currency, gross, commission_ttc, commission_ht, vat_percent, vat_amount, net_paid,
                            withholding_percent, withholding_amount, description, issuer_name, issuer_tax_id, issuer_address, recipient_name, recipient_tax_id,
                            recipient_address, issued_at)
                        VALUES (:number, :kind, :user, :creator, :payment, :split, :booking, :campaign, :currency, :gross,
                            :ttc, :ht, :vatPercent, :vat, :net, :withholdingPercent, :withholding, :description, :issuerName, :issuerTaxId, :issuerAddress,
                            :recipientName, :recipientTaxId, :recipientAddress, :issuedAt)
                        """)
                .param("number", nextNumber(kind, year)).param("kind", kind.name())
                .param("user", creator.getUserId()).param("creator", payee.creatorId())
                .param("payment", payment.getId()).param("split", split.getId())
                .param("booking", bookingOf(payment)).param("campaign", payment.getUgcCampaignId())
                .param("currency", payment.getCurrency()).param("gross", payee.gross()).param("ttc", ttc).param("ht", ht)
                .param("vatPercent", vatPercent).param("vat", vat).param("net", net)
                .param("withholdingPercent", payee.withholdingPercent()).param("withholding", payee.withholding())
                .param("description", description)
                .param("issuerName", issuerName).param("issuerTaxId", issuerTaxId)
                .param("issuerAddress", settings.getString(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS))
                .param("recipientName", recipientName).param("recipientTaxId", recipientTaxId)
                .param("recipientAddress", recipientAddress).param("issuedAt", Timestamp.from(now))
                .update();
    }

    // ------------------------------------------------------------------ lecture

    private static final String SELECT = """
            SELECT id, number, kind, issued_at, currency, gross, commission_ttc, commission_ht, vat_percent, vat_amount,
                   net_paid, withholding_percent, withholding_amount, description, issuer_name, issuer_tax_id, recipient_name, recipient_tax_id, recipient_address,
                   booking_id, ugc_campaign_id
              FROM invoices
            """;

    private static InvoiceView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new InvoiceView(rs.getObject("id", UUID.class), rs.getString("number"),
                InvoiceKind.valueOf(rs.getString("kind")), rs.getTimestamp("issued_at").toInstant(),
                rs.getString("currency").trim(), rs.getBigDecimal("gross"), rs.getBigDecimal("commission_ttc"),
                rs.getBigDecimal("commission_ht"), rs.getBigDecimal("vat_percent"), rs.getBigDecimal("vat_amount"),
                rs.getBigDecimal("net_paid"), rs.getBigDecimal("withholding_percent"),
                rs.getBigDecimal("withholding_amount"), rs.getString("description"), rs.getString("issuer_name"),
                rs.getString("issuer_tax_id"), rs.getString("recipient_name"), rs.getString("recipient_tax_id"),
                rs.getString("recipient_address"), rs.getObject("booking_id", UUID.class),
                rs.getObject("ugc_campaign_id", UUID.class));
    }

    /** Mes documents (destinataire), du plus récent au plus ancien. */
    @Transactional(readOnly = true)
    public PageResponse<InvoiceView> mine(Actor actor, InvoiceKind kind, Pageable pageable) {
        return page("recipient_user_id = :user", actor.userId(), kind, null, pageable);
    }

    /** Tous les documents, filtrés par type et année (comptable, déclarations). */
    @Transactional(readOnly = true)
    public PageResponse<InvoiceView> all(Actor actor, InvoiceKind kind, Integer year, Pageable pageable) {
        requireAdmin(actor);
        return page("TRUE", null, kind, year, pageable);
    }

    private PageResponse<InvoiceView> page(String scope, UUID user, InvoiceKind kind, Integer year, Pageable pageable) {
        StringBuilder where = new StringBuilder(" WHERE ").append(scope);
        if (kind != null) {
            where.append(" AND kind = :kind");
        }
        if (year != null) {
            where.append(" AND number LIKE :yearPrefix");
        }
        var count = jdbc.sql("SELECT count(*) FROM invoices" + where);
        var list = jdbc.sql(SELECT + where + " ORDER BY issued_at DESC, number DESC LIMIT :limit OFFSET :offset");
        for (var q : new org.springframework.jdbc.core.simple.JdbcClient.StatementSpec[]{count, list}) {
            if (user != null) {
                q.param("user", user);
            }
            if (kind != null) {
                q.param("kind", kind.name());
            }
            if (year != null) {
                q.param("yearPrefix", "%-" + year + "-%");
            }
        }
        long total = count.query(Long.class).single();
        List<InvoiceView> content = list.param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset()).query(InvoiceService::map).list();
        int pages = (int) Math.ceil(total / (double) pageable.getPageSize());
        return new PageResponse<>(content, pageable.getPageNumber(), pageable.getPageSize(), total, pages);
    }

    /** Un document, visible de son destinataire et de l'admin ; pour un tiers : 404. */
    @Transactional(readOnly = true)
    public InvoiceView get(Actor actor, UUID id) {
        InvoiceView v = jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(InvoiceService::map).optional()
                .orElseThrow(() -> new ResourceNotFoundException("invoice", id));
        if (!actor.isAdmin()) {
            UUID owner = jdbc.sql("SELECT recipient_user_id FROM invoices WHERE id = :id").param("id", id)
                    .query(UUID.class).single();
            if (!owner.equals(actor.userId())) {
                throw new ResourceNotFoundException("invoice", id);
            }
        }
        return v;
    }

    public record Pdf(String filename, byte[] bytes) {
    }

    @Transactional(readOnly = true)
    public Pdf pdf(Actor actor, UUID id) {
        InvoiceView v = get(actor, id);
        return new Pdf(v.number() + ".pdf", InvoicePdf.render(v));
    }

    // ------------------------------------------------------------------ identité de facturation

    @Transactional(readOnly = true)
    public Optional<BillingProfileView> billingProfile(UUID userId) {
        return jdbc.sql("SELECT legal_name, tax_id, address, country FROM billing_profiles WHERE user_id = :u")
                .param("u", userId).query((rs, i) -> new BillingProfileView(rs.getString("legal_name"),
                        rs.getString("tax_id"), rs.getString("address"), rs.getString("country").trim())).optional();
    }

    @Transactional(readOnly = true)
    public BillingProfileView myBillingProfile(Actor actor) {
        return billingProfile(actor.userId()).orElseThrow(() -> new ResourceNotFoundException("billing profile", actor.userId()));
    }

    @Transactional
    public BillingProfileView saveBillingProfile(Actor actor, BillingProfileRequest r) {
        String taxId = r.taxId() == null || r.taxId().isBlank() ? null : r.taxId().trim();
        jdbc.sql("""
                        INSERT INTO billing_profiles (user_id, legal_name, tax_id, address, country)
                        VALUES (:u, :name, :tax, :address, :country)
                        ON CONFLICT (user_id) DO UPDATE SET legal_name = :name, tax_id = :tax, address = :address,
                            country = :country, updated_at = now()
                        """).param("u", actor.userId()).param("name", r.legalName().trim()).param("tax", taxId)
                .param("address", r.address().trim()).param("country", r.country().toUpperCase(Locale.ROOT)).update();
        return myBillingProfile(actor);
    }

    // ------------------------------------------------------------------ réglages

    /** Contrôle des réglages de facturation (appelé par l'admin avant d'écrire). */
    public void validateSetting(String key, String value) {
        switch (key) {
            case PlatformSettingsService.Keys.INVOICE_VAT_PERCENT -> {
                try {
                    BigDecimal p = new BigDecimal(value.trim());
                    if (p.signum() < 0 || p.compareTo(BigDecimal.valueOf(100)) > 0) {
                        throw new NumberFormatException();
                    }
                } catch (NumberFormatException e) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "invoice_vat_percent must be between 0 and 100");
                }
            }
            case PlatformSettingsService.Keys.INVOICING_ENABLED -> {
                if ("true".equalsIgnoreCase(value.trim()) && (blank(PlatformSettingsService.Keys.INVOICE_ISSUER_NAME)
                        || blank(PlatformSettingsService.Keys.INVOICE_ISSUER_TAX_ID)
                        || blank(PlatformSettingsService.Keys.INVOICE_ISSUER_ADDRESS))) {
                    throw new BusinessRuleException("INVOICING_NOT_CONFIGURED",
                            "Fill in the issuer name, tax id and address before enabling invoicing");
                }
            }
            default -> {
            }
        }
    }

    private boolean blank(String key) {
        return settings.find(key).map(String::isBlank).orElse(true);
    }

    private static void requireAdmin(Actor actor) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator can list every invoice");
        }
    }
}
