package com.yougc.service;

import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.util.Currencies;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;

/**
 * Retenue à la source sur les versements aux créateurs. <b>Désactivée par défaut</b> : sans {@code withholding_enabled},
 * rien ne change. Elle ne s'active qu'avec un taux > 0 ET la facturation active (le certificat de retenue que doit
 * recevoir le créateur est émis par {@link InvoiceService}). Le montant retenu quitte le versement du créateur et
 * est posé sur le compte {@code TAX} du grand livre : le <b>reversement à l'administration fiscale se fait hors
 * plateforme</b> (le comptable s'appuie sur la liste des certificats). Taux, base et exonérations sont à valider
 * par un comptable.
 */
@Service
public class WithholdingService {

    /** Résultat pour un versement : montant retenu et taux appliqué (0 / 0 si rien n'est retenu). */
    public record Result(BigDecimal amount, BigDecimal percent) {
        public static final Result NONE = new Result(BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private final JdbcClient jdbc;
    private final PlatformSettingsService settings;
    private final AuditService audit;

    public WithholdingService(JdbcClient jdbc, PlatformSettingsService settings, AuditService audit) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ calcul (pur, testé)

    /**
     * Montant retenu : {@code percent} % de la base (NET = brut − commission, GROSS = brut), arrondi à la précision de la
     * devise, sans jamais dépasser ce que le créateur recevrait (brut − commission).
     */
    static BigDecimal compute(BigDecimal gross, BigDecimal fee, BigDecimal percent, boolean baseGross, String currency) {
        if (percent.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal payable = gross.subtract(fee);
        BigDecimal base = baseGross ? gross : payable;
        BigDecimal withheld = base.multiply(percent).divide(BigDecimal.valueOf(100), Currencies.decimals(currency), RoundingMode.HALF_UP);
        return withheld.min(payable).max(BigDecimal.ZERO);
    }

    // ------------------------------------------------------------------ utilisation par le séquestre

    public boolean enabled() {
        return settings.find(PlatformSettingsService.Keys.WITHHOLDING_ENABLED).map(v -> "true".equalsIgnoreCase(v.trim())).orElse(false);
    }

    /** Ce qui est retenu sur le versement de ce créateur ; {@link Result#NONE} si désactivée ou créateur exonéré. */
    @Transactional(readOnly = true)
    public Result forCreator(UUID creatorId, BigDecimal gross, BigDecimal fee, String currency) {
        if (!enabled()) {
            return Result.NONE;
        }
        BigDecimal percent = settings.getDecimal(PlatformSettingsService.Keys.WITHHOLDING_PERCENT);
        if (percent.signum() <= 0 || exempt(creatorId)) {
            return Result.NONE;
        }
        boolean baseGross = "GROSS".equalsIgnoreCase(settings.getString(PlatformSettingsService.Keys.WITHHOLDING_BASE).trim());
        BigDecimal amount = compute(gross, fee, percent, baseGross, currency);
        return amount.signum() == 0 ? Result.NONE : new Result(amount, percent);
    }

    private boolean exempt(UUID creatorId) {
        return jdbc.sql("SELECT withholding_exempt FROM creators WHERE id = :id").param("id", creatorId)
                .query(Boolean.class).optional().orElse(false);
    }

    // ------------------------------------------------------------------ exonération (admin)

    /** Exonère un créateur (ou rétablit la retenue). Sans effet sur les parts déjà libérées. Auditée. */
    @Transactional
    public void setExempt(UUID adminId, UUID creatorId, boolean exempt) {
        Boolean before = jdbc.sql("SELECT withholding_exempt FROM creators WHERE id = :id").param("id", creatorId)
                .query(Boolean.class).optional().orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
        jdbc.sql("UPDATE creators SET withholding_exempt = :e WHERE id = :id").param("e", exempt).param("id", creatorId).update();
        audit.record(adminId, "WITHHOLDING_EXEMPTION_CHANGED", "Creator", creatorId, Map.of("exempt", before), Map.of("exempt", exempt));
    }

    // ------------------------------------------------------------------ réglages

    /** Contrôle des réglages de retenue (appelé par l'admin avant d'écrire). */
    public void validateSetting(String key, String value) {
        switch (key) {
            case PlatformSettingsService.Keys.WITHHOLDING_PERCENT -> {
                BigDecimal p = parsePercent(value);
                if (p.signum() == 0 && enabled()) {
                    throw new BusinessRuleException("WITHHOLDING_NOT_CONFIGURED",
                            "Disable the withholding tax before setting its rate to 0");
                }
            }
            case PlatformSettingsService.Keys.WITHHOLDING_BASE -> {
                String v = value.trim().toUpperCase(java.util.Locale.ROOT);
                if (!v.equals("NET") && !v.equals("GROSS")) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "withholding_base must be NET or GROSS");
                }
            }
            case PlatformSettingsService.Keys.WITHHOLDING_ENABLED -> {
                if ("true".equalsIgnoreCase(value.trim())) {
                    if (settings.getDecimal(PlatformSettingsService.Keys.WITHHOLDING_PERCENT).signum() <= 0) {
                        throw new BusinessRuleException("WITHHOLDING_NOT_CONFIGURED", "Set a withholding rate above 0 first");
                    }
                    requireInvoicing();
                }
            }
            case PlatformSettingsService.Keys.INVOICING_ENABLED -> {
                if (!"true".equalsIgnoreCase(value.trim()) && enabled()) {
                    throw new BusinessRuleException("WITHHOLDING_NEEDS_INVOICING",
                            "Disable the withholding tax before disabling invoicing (the certificates are issued with it)");
                }
            }
            default -> {
            }
        }
    }

    private void requireInvoicing() {
        boolean invoicing = settings.find(PlatformSettingsService.Keys.INVOICING_ENABLED)
                .map(v -> "true".equalsIgnoreCase(v.trim())).orElse(false);
        if (!invoicing) {
            throw new BusinessRuleException("WITHHOLDING_NEEDS_INVOICING",
                    "Enable invoicing first: the withholding certificate is issued with the invoices");
        }
    }

    private static BigDecimal parsePercent(String value) {
        try {
            BigDecimal p = new BigDecimal(value.trim());
            if (p.signum() < 0 || p.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new NumberFormatException();
            }
            return p;
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "withholding_percent must be between 0 and 100");
        }
    }
}
