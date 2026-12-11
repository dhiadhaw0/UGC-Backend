package com.yougc.service;

import com.yougc.enums.CreatorBadge;
import com.yougc.enums.VerificationStatus;
import com.yougc.service.BadgePolicy.Inputs;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Les badges sont calculés, jamais saisis : chaque seuil se vérifie à la limite. */
class BadgePolicyTest {

    private static Inputs strong() {
        return new Inputs(VerificationStatus.VERIFIED, new BigDecimal("4.80"), 12, 20, 20, 100, 10, 3);
    }

    private static Inputs with(VerificationStatus v, String rating, int ratings, int completed, int finished,
                               Integer success, int responded, Integer hours) {
        return new Inputs(v, new BigDecimal(rating), ratings, completed, finished, success, responded, hours);
    }

    @Test
    void anExperiencedAndFastCreatorGetsEveryBadge() {
        assertThat(BadgePolicy.evaluate(strong())).containsExactly(CreatorBadge.VERIFIED, CreatorBadge.TOP_CREATOR,
                CreatorBadge.FAST_RESPONDER, CreatorBadge.RELIABLE);
    }

    @Test
    void aNewCreatorHasNoBadgeUntilVerifiedAndNeverGetsOneFromNothing() {
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 0, null, 0, null))).isEmpty();
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.VERIFIED, "0", 0, 0, 0, null, 0, null)))
                .containsExactly(CreatorBadge.VERIFIED);
    }

    @Test
    void verifiedBadgeFollowsTheVerificationStatusOnly() {
        for (VerificationStatus v : VerificationStatus.values()) {
            List<CreatorBadge> badges = BadgePolicy.evaluate(with(v, "4.80", 12, 20, 20, 100, 10, 3));
            assertThat(badges.contains(CreatorBadge.VERIFIED)).as(v.name()).isEqualTo(v == VerificationStatus.VERIFIED);
        }
    }

    @Test
    void topCreatorNeedsRatingReviewsAndCompletedBookingsAtTheirThresholds() {
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.VERIFIED, "4.50", 5, 5, 5, 100, 0, null)))
                .contains(CreatorBadge.TOP_CREATOR);
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.VERIFIED, "4.49", 5, 5, 5, 100, 0, null)))
                .doesNotContain(CreatorBadge.TOP_CREATOR);
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.VERIFIED, "5.00", 4, 5, 5, 100, 0, null)))
                .doesNotContain(CreatorBadge.TOP_CREATOR);
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.VERIFIED, "5.00", 5, 4, 4, 100, 0, null)))
                .doesNotContain(CreatorBadge.TOP_CREATOR);
    }

    @Test
    void fastResponderNeedsEnoughAnswersWithinADay() {
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 0, null, 3, 24)))
                .containsExactly(CreatorBadge.FAST_RESPONDER);
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 0, null, 3, 25))).isEmpty();
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 0, null, 2, 1))).isEmpty();
    }

    @Test
    void reliableNeedsEnoughFinishedBookingsAndAHighSuccessRate() {
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 5, 95, 0, null)))
                .containsExactly(CreatorBadge.RELIABLE);
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 5, 94, 0, null))).isEmpty();
        assertThat(BadgePolicy.evaluate(with(VerificationStatus.PENDING, "0", 0, 0, 4, 100, 0, null))).isEmpty();
    }

    @Test
    void aMissingRatingNeverBlowsUp() {
        assertThat(BadgePolicy.evaluate(new Inputs(VerificationStatus.VERIFIED, null, 9, 9, 0, null, 0, null)))
                .containsExactly(CreatorBadge.VERIFIED);
    }
}
