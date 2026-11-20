package com.yougc.service;

import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcDeliverable;
import com.yougc.entity.UgcShipping;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.DeliverableStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.MediaType;
import com.yougc.enums.ShippingStatus;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.repository.UgcCampaignStatusHistoryRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Les quatre machines à états de la phase 7 : chaque transition autorisée passe, toutes les autres sont refusées. */
class UgcStateMachinesTest {

    // ------------------------------------------------------------------ campagne

    private static final Map<CampaignStatus, Set<CampaignStatus>> CAMPAIGN = Map.of(
            CampaignStatus.SETUP, EnumSet.of(CampaignStatus.MATCHING, CampaignStatus.CANCELLED),
            CampaignStatus.MATCHING, EnumSet.of(CampaignStatus.ACTIVE, CampaignStatus.CANCELLED),
            CampaignStatus.ACTIVE, EnumSet.of(CampaignStatus.REVIEWING, CampaignStatus.CANCELLED),
            CampaignStatus.REVIEWING, EnumSet.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED),
            CampaignStatus.COMPLETED, EnumSet.noneOf(CampaignStatus.class),
            CampaignStatus.CANCELLED, EnumSet.noneOf(CampaignStatus.class));

    @ParameterizedTest
    @EnumSource(CampaignStatus.class)
    void campaignTransitions(CampaignStatus from) {
        UgcCampaignStateMachine machine = new UgcCampaignStateMachine(Mockito.mock(UgcCampaignStatusHistoryRepository.class), Clock.systemUTC());
        for (CampaignStatus to : CampaignStatus.values()) {
            UgcCampaign campaign = new UgcCampaign(UUID.randomUUID());
            campaign.applyStatus(from);
            if (CAMPAIGN.get(from).contains(to)) {
                assertThat(machine.transition(campaign, to, null, "test")).isEqualTo(from);
                assertThat(campaign.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(campaign, to, null, "test")).isInstanceOf(IllegalStateTransitionException.class);
                assertThat(campaign.getStatus()).isEqualTo(from);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = {"SETUP", "MATCHING", "ACTIVE", "REVIEWING"})
    void aCampaignCanBeCancelledAnyTimeBeforeCompleted(CampaignStatus from) {
        assertThat(new UgcCampaignStateMachine(Mockito.mock(UgcCampaignStatusHistoryRepository.class), Clock.systemUTC())
                .canTransition(from, CampaignStatus.CANCELLED)).isTrue();
    }

    // ------------------------------------------------------------------ créateur de campagne

    private static final Map<CreatorCampaignStatus, Set<CreatorCampaignStatus>> CREATOR = Map.of(
            CreatorCampaignStatus.PENDING, EnumSet.of(CreatorCampaignStatus.ACCEPTED, CreatorCampaignStatus.DECLINED, CreatorCampaignStatus.REPLACED),
            CreatorCampaignStatus.ACCEPTED, EnumSet.of(CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.REMOVED),
            CreatorCampaignStatus.DECLINED, EnumSet.of(CreatorCampaignStatus.REPLACED),
            CreatorCampaignStatus.REPLACED, EnumSet.noneOf(CreatorCampaignStatus.class),
            CreatorCampaignStatus.DELIVERED, EnumSet.of(CreatorCampaignStatus.PAID),
            CreatorCampaignStatus.PAID, EnumSet.noneOf(CreatorCampaignStatus.class),
            CreatorCampaignStatus.REMOVED, EnumSet.noneOf(CreatorCampaignStatus.class));

    @ParameterizedTest
    @EnumSource(CreatorCampaignStatus.class)
    void campaignCreatorTransitions(CreatorCampaignStatus from) {
        CampaignCreatorStateMachine machine = new CampaignCreatorStateMachine();
        for (CreatorCampaignStatus to : CreatorCampaignStatus.values()) {
            CampaignCreator cc = new CampaignCreator(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN, 1000, new BigDecimal("0.5"));
            cc.applyStatus(from);
            if (CREATOR.get(from).contains(to)) {
                assertThat(machine.transition(cc, to)).isEqualTo(from);
                assertThat(cc.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(cc, to)).isInstanceOf(IllegalStateTransitionException.class);
            }
        }
    }

    // ------------------------------------------------------------------ contenu

    private static final Map<DeliverableStatus, Set<DeliverableStatus>> DELIVERABLE = Map.of(
            DeliverableStatus.PENDING, EnumSet.of(DeliverableStatus.APPROVED, DeliverableStatus.REVISION),
            DeliverableStatus.REVISION, EnumSet.of(DeliverableStatus.PENDING),
            DeliverableStatus.APPROVED, EnumSet.noneOf(DeliverableStatus.class));

    @ParameterizedTest
    @EnumSource(DeliverableStatus.class)
    void deliverableTransitions(DeliverableStatus from) {
        UgcDeliverableStateMachine machine = new UgcDeliverableStateMachine();
        for (DeliverableStatus to : DeliverableStatus.values()) {
            UgcDeliverable d = new UgcDeliverable(UUID.randomUUID(), DeliverableType.FINAL, "http://x/f.png", "k", MediaType.IMAGE, 10, Instant.now());
            d.applyStatus(from);
            if (DELIVERABLE.get(from).contains(to)) {
                assertThat(machine.transition(d, to)).isEqualTo(from);
            } else {
                assertThatThrownBy(() -> machine.transition(d, to)).isInstanceOf(IllegalStateTransitionException.class);
            }
        }
    }

    // ------------------------------------------------------------------ envoi

    private static final Map<ShippingStatus, Set<ShippingStatus>> SHIPPING = Map.of(
            ShippingStatus.TO_SHIP, EnumSet.of(ShippingStatus.SHIPPED),
            ShippingStatus.SHIPPED, EnumSet.of(ShippingStatus.DELIVERED, ShippingStatus.RECEIVED, ShippingStatus.LOST),
            ShippingStatus.DELIVERED, EnumSet.of(ShippingStatus.RECEIVED, ShippingStatus.LOST),
            ShippingStatus.RECEIVED, EnumSet.noneOf(ShippingStatus.class),
            ShippingStatus.LOST, EnumSet.of(ShippingStatus.SHIPPED));

    @ParameterizedTest
    @EnumSource(ShippingStatus.class)
    void shippingTransitions(ShippingStatus from) {
        ShippingStateMachine machine = new ShippingStateMachine();
        for (ShippingStatus to : ShippingStatus.values()) {
            UgcShipping s = new UgcShipping(UUID.randomUUID());
            s.applyStatus(from);
            if (SHIPPING.get(from).contains(to)) {
                assertThat(machine.transition(s, to)).isEqualTo(from);
            } else {
                assertThatThrownBy(() -> machine.transition(s, to)).isInstanceOf(IllegalStateTransitionException.class);
            }
        }
    }
}
