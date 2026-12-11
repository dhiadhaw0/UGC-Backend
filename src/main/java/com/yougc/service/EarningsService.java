package com.yougc.service;

import com.yougc.dto.EarningsDtos.EarningItem;
import com.yougc.dto.EarningsDtos.EarningsTotal;
import com.yougc.dto.EarningsDtos.EarningsView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Gains d'un créateur (lecture seule) : totaux par devise et liste paginée de ses parts. Seuls les paiements réellement
 * encaissés comptent ; aucune écriture, aucun nouveau montant n'est calculé ici au-delà de sommes exactes ({@link BigDecimal}).
 */
@Service
public class EarningsService {

    /** Un paiement {@code PENDING} ou {@code FAILED} n'a rien mis en séquestre. */
    private static final Set<PaymentStatus> PAID = EnumSet.of(PaymentStatus.ESCROWED, PaymentStatus.PARTIALLY_RELEASED,
            PaymentStatus.RELEASED, PaymentStatus.REFUNDED);
    private static final Set<String> SORTABLE = Set.of("createdAt", "releasedAt", "amount");

    private final PaymentSplitRepository splits;
    private final CreatorProfileService creators;

    public EarningsService(PaymentSplitRepository splits, CreatorProfileService creators) {
        this.splits = splits;
        this.creators = creators;
    }

    @Transactional(readOnly = true)
    public EarningsView earningsOf(UUID creatorUserId, Pageable pageable) {
        UUID creatorId = creators.creatorIdOf(creatorUserId);
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        PageResponse<EarningItem> items = PageResponse.from(splits.earningsOf(creatorId, PAID, safe), i -> i);
        return new EarningsView(totalsOf(creatorId), items);
    }

    private List<EarningsTotal> totalsOf(UUID creatorId) {
        Map<String, BigDecimal[]> byCurrency = new LinkedHashMap<>(); // {inEscrow, released, fees, refunded, withheld}
        for (Object[] row : splits.totalsOf(creatorId, PAID)) {
            String currency = (String) row[0];
            SplitStatus status = (SplitStatus) row[1];
            BigDecimal amount = (BigDecimal) row[2];
            BigDecimal fee = (BigDecimal) row[3];
            BigDecimal withheld = (BigDecimal) row[4];
            BigDecimal[] t = byCurrency.computeIfAbsent(currency,
                    c -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
            switch (status) {
                case PENDING -> t[0] = t[0].add(amount);
                case RELEASED -> {
                    t[1] = t[1].add(amount.subtract(fee).subtract(withheld));
                    t[2] = t[2].add(fee);
                    t[4] = t[4].add(withheld);
                }
                case REFUNDED -> t[3] = t[3].add(amount);
            }
        }
        return byCurrency.entrySet().stream()
                .map(e -> new EarningsTotal(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3], e.getValue()[4]))
                .toList();
    }
}
