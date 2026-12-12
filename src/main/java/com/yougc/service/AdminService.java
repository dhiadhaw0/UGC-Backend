package com.yougc.service;

import com.yougc.dto.AdminDtos.AdminPaymentView;
import com.yougc.dto.AdminDtos.DashboardView;
import com.yougc.dto.AdminDtos.RateRangeUpdate;
import com.yougc.dto.AdminDtos.SettingView;
import com.yougc.dto.CatalogViews.RateRangeView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.entity.RateRange;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.CatalogMapper;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.repository.RateRangeRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Back-office (M16) : suivi des paiements, tableau de bord, tarifs et paramètres (toujours audités). */
@Service
public class AdminService {

    private static final Set<String> SORTABLE = Set.of("createdAt", "amount", "status");

    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final RateRangeRepository rateRanges;
    private final CatalogMapper catalogMapper;
    private final PlatformSettingsService settings;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final InvoiceService invoices;
    private final WithholdingService withholding;
    private final WalletService wallet;
    private final RewardsService rewards;

    public AdminService(PaymentRepository payments, PaymentSplitRepository splits, RateRangeRepository rateRanges,
                        CatalogMapper catalogMapper, PlatformSettingsService settings, AuditService audit, JdbcClient jdbc,
                        InvoiceService invoices, WithholdingService withholding, WalletService wallet,
                        RewardsService rewards) {
        this.payments = payments;
        this.splits = splits;
        this.rateRanges = rateRanges;
        this.catalogMapper = catalogMapper;
        this.settings = settings;
        this.audit = audit;
        this.jdbc = jdbc;
        this.invoices = invoices;
        this.withholding = withholding;
        this.wallet = wallet;
        this.rewards = rewards;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminPaymentView> payments(PaymentStatus status, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<Payment> page = status == null ? payments.findAll(safe) : payments.findByStatus(status, safe);
        Map<UUID, BigDecimal> escrow = splits.findByPaymentIdIn(page.getContent().stream().map(Payment::getId).toList()).stream()
                .filter(s -> s.getStatus() == SplitStatus.PENDING)
                .collect(Collectors.groupingBy(PaymentSplit::getPaymentId,
                        Collectors.reducing(BigDecimal.ZERO, PaymentSplit::getAmount, BigDecimal::add)));
        return PageResponse.from(page, p -> new AdminPaymentView(p.getId(), p.getBookingId(), p.getBrandId(), p.getAmount(),
                p.getPlatformFee(), p.getCurrency(), p.getStatus(), p.getPaidAt(), escrow.getOrDefault(p.getId(), BigDecimal.ZERO)));
    }

    @Transactional(readOnly = true)
    public DashboardView dashboard() {
        return new DashboardView(
                countBy("SELECT user_type AS k, count(*) AS n FROM users WHERE deleted_at IS NULL GROUP BY user_type"),
                count("SELECT count(*) FROM creators WHERE verification_status = 'PENDING' AND deleted_at IS NULL"),
                countBy("SELECT status AS k, count(*) AS n FROM bookings WHERE deleted_at IS NULL GROUP BY status"),
                countBy("SELECT status AS k, count(*) AS n FROM payments WHERE deleted_at IS NULL GROUP BY status"),
                money("SELECT COALESCE(SUM(amount), 0) FROM payment_splits WHERE status = 'PENDING'"),
                money("SELECT COALESCE(SUM(amount - platform_fee - withholding_amount), 0) FROM payment_splits WHERE status = 'RELEASED'"),
                money("SELECT COALESCE(SUM(platform_fee), 0) FROM payment_splits WHERE status = 'RELEASED'"),
                money("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE status <> 'FAILED'"),
                count("SELECT count(*) FROM disputes WHERE status IN ('OPEN', 'UNDER_REVIEW')"));
    }

    /** Met à jour (ou crée) des fourchettes de tarifs ; chaque changement est audité (avant / après). */
    @Transactional
    public List<RateRangeView> updateRateRanges(UUID adminId, List<RateRangeUpdate> updates) {
        List<RateRangeView> out = new ArrayList<>();
        for (RateRangeUpdate u : updates) {
            if (u.minRate().compareTo(u.maxRate()) > 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                        "minRate must not exceed maxRate (" + u.role() + " / " + u.budgetTier() + ")");
            }
            RateRange range = rateRanges.findByRoleAndBudgetTier(u.role(), u.budgetTier()).orElse(null);
            Map<String, Object> before = range == null ? null : bounds(range.getMinRate(), range.getMaxRate());
            if (range == null) {
                range = rateRanges.save(new RateRange(u.role(), u.budgetTier(), Currencies.checkedAmount(u.minRate(), Currencies.PLATFORM), Currencies.checkedAmount(u.maxRate(), Currencies.PLATFORM)));
            } else {
                range.updateBounds(Currencies.checkedAmount(u.minRate(), Currencies.PLATFORM), Currencies.checkedAmount(u.maxRate(), Currencies.PLATFORM));
            }
            rateRanges.flush();
            audit.record(adminId, "RATE_RANGE_UPDATED", "RateRange", range.getId(), before, bounds(u.minRate(), u.maxRate()));
            out.add(catalogMapper.toView(range));
        }
        return out;
    }

    @Transactional
    public SettingView updateSetting(UUID adminId, String key, String value) {
        String before = settings.find(key).orElseThrow(() -> new ResourceNotFoundException("platform setting", key));
        invoices.validateSetting(key, value);
        withholding.validateSetting(key, value);
        wallet.validateSetting(key, value);
        rewards.validateSetting(key, value);
        settings.update(key, value, adminId);
        audit.record(adminId, "SETTING_UPDATED", "PlatformSetting", null, Map.of("key", key, "value", before),
                Map.of("key", key, "value", value));
        return new SettingView(key, value);
    }

    private static Map<String, Object> bounds(BigDecimal min, BigDecimal max) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("minRate", min.toPlainString());
        m.put("maxRate", max.toPlainString());
        return m;
    }

    private long count(String sql) {
        Long n = jdbc.sql(sql).query(Long.class).single();
        return n == null ? 0 : n;
    }

    private BigDecimal money(String sql) {
        return jdbc.sql(sql).query(BigDecimal.class).single().setScale(Currencies.platformDecimals(), java.math.RoundingMode.HALF_UP);
    }

    private Map<String, Long> countBy(String sql) {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.sql(sql).query((rs, i) -> {
            out.put(rs.getString("k"), rs.getLong("n"));
            return null;
        }).list();
        return out;
    }
}
