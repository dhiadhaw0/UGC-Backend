package com.yougc.util;

import com.yougc.util.ShareAllocator.Allocation;
import com.yougc.util.ShareAllocator.Share;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShareAllocatorTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANA = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID BEN = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private static BigDecimal money(String v) {
        return new BigDecimal(v);
    }

    private static BigDecimal sum(List<Allocation> list) {
        return list.stream().map(Allocation::gross).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void splitsExactlyWhenPercentagesDivideTheAmount() {
        List<Allocation> out = ShareAllocator.allocate(money("1000.00"), OWNER,
                List.of(new Share(OWNER, 5_000), new Share(ANA, 3_000), new Share(BEN, 2_000)));

        assertThat(out).containsExactly(new Allocation(OWNER, money("500.00")),
                new Allocation(ANA, money("300.00")), new Allocation(BEN, money("200.00")));
    }

    @Test
    void theRoundingRemainderGoesToTheOwnerAndNoCentIsLost() {
        // 100,01 € à 33,33 % / 33,33 % : chaque membre a 33,33 € (arrondi bas), le propriétaire reste avec 33,35 €
        List<Allocation> out = ShareAllocator.allocate(money("100.01"), OWNER,
                List.of(new Share(OWNER, 3_334), new Share(ANA, 3_333), new Share(BEN, 3_333)));

        assertThat(sum(out)).isEqualByComparingTo("100.01");
        assertThat(out.get(0)).isEqualTo(new Allocation(OWNER, money("33.35")));
        assertThat(out).extracting(Allocation::gross).allMatch(g -> g.scale() == 2);
    }

    @Test
    void theOwnerGetsTheRemainderEvenWithoutAShare() {
        List<Allocation> out = ShareAllocator.allocate(money("0.05"), OWNER, List.of(new Share(ANA, 9_999)));

        // 0,05 € x 99,99 % = 0,049995 € : Ana reçoit 0,04 € (arrondi bas), le propriétaire garde le centime restant
        assertThat(out).containsExactly(new Allocation(OWNER, money("0.01")), new Allocation(ANA, money("0.04")));
        assertThat(sum(out)).isEqualByComparingTo("0.05");
    }

    @Test
    void aMemberWhoseShareRoundsToZeroIsSkipped() {
        List<Allocation> out = ShareAllocator.allocate(money("0.10"), OWNER,
                List.of(new Share(OWNER, 9_990), new Share(ANA, 10)));

        assertThat(out).containsExactly(new Allocation(OWNER, money("0.10")));
    }

    @Test
    void everyAmountAddsUpForManyShapes() {
        int[][] shapes = {{10_000}, {9_000, 1_000}, {3_333, 3_333, 3_334}, {1, 9_999}, {2_500, 2_500, 2_500, 2_500}};
        for (int cents = 1; cents <= 400; cents += 7) {
            BigDecimal amount = BigDecimal.valueOf(cents, 2);
            for (int[] shape : shapes) {
                List<Share> shares = new java.util.ArrayList<>();
                shares.add(new Share(OWNER, shape[0]));
                for (int i = 1; i < shape.length; i++) {
                    shares.add(new Share(new UUID(0, i + 1), shape[i]));
                }
                assertThat(sum(ShareAllocator.allocate(amount, OWNER, shares))).isEqualByComparingTo(amount);
            }
        }
    }

    @Test
    void refusesSharesAboveOneHundredPercentOrNegative() {
        assertThatThrownBy(() -> ShareAllocator.allocate(money("10.00"), OWNER,
                List.of(new Share(OWNER, 6_000), new Share(ANA, 5_000)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShareAllocator.allocate(money("10.00"), OWNER,
                List.of(new Share(ANA, -1)))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAnAmountThatIsNotMoney() {
        assertThatThrownBy(() -> ShareAllocator.allocate(money("0.00"), OWNER, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShareAllocator.allocate(money("1.005"), OWNER, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void worksInMillimesForTheDinar() {
        List<Allocation> out = ShareAllocator.allocate(money("100.001"), OWNER,
                List.of(new Share(ANA, 3333), new Share(BEN, 3333)), 3);

        assertThat(sum(out)).isEqualByComparingTo("100.001");
        assertThat(out).extracting(Allocation::gross).allSatisfy(a -> assertThat(a.stripTrailingZeros().scale()).isLessThanOrEqualTo(3));
        assertThat(out.stream().filter(a -> a.creatorId().equals(ANA)).findFirst().orElseThrow().gross()).isEqualByComparingTo("33.330");
    }

    @Test
    void aThirdDecimalIsRefusedWhenTheCurrencyHasTwo() {
        assertThatThrownBy(() -> ShareAllocator.allocate(money("10.005"), OWNER, List.of(new Share(ANA, 5000)), 2))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAmountStoredWithATrailingZeroIsStillAnEuroAmount() {
        assertThat(sum(ShareAllocator.allocate(money("10.050"), OWNER, List.of(new Share(ANA, 5000)))))
                .isEqualByComparingTo("10.05");
    }
}
