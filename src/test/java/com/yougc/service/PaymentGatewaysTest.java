package com.yougc.service;

import com.yougc.config.PaymentsProperties;
import com.yougc.enums.PaymentProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Le registre des passerelles : fournisseur actif, résolution par fournisseur, démarrage refusé si incohérent. */
class PaymentGatewaysTest {

    private static PaymentGateway gateway(PaymentProvider provider) {
        PaymentGateway g = mock(PaymentGateway.class);
        when(g.provider()).thenReturn(provider);
        return g;
    }

    @Test
    void theActiveGatewayIsTheConfiguredOne() {
        PaymentGateway stripe = gateway(PaymentProvider.STRIPE);

        PaymentGateways gateways = new PaymentGateways(List.of(stripe), new PaymentsProperties(PaymentProvider.STRIPE));

        assertThat(gateways.active()).isSameAs(stripe);
        assertThat(gateways.forProvider(PaymentProvider.STRIPE)).isSameAs(stripe);
    }

    @Test
    void startupFailsWhenTheConfiguredProviderHasNoAdapter() {
        assertThatThrownBy(() -> new PaymentGateways(List.of(), new PaymentsProperties(PaymentProvider.STRIPE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PAYMENTS_PROVIDER=STRIPE");
    }

    @Test
    void startupFailsWhenTwoAdaptersClaimTheSameProvider() {
        assertThatThrownBy(() -> new PaymentGateways(
                List.of(gateway(PaymentProvider.STRIPE), gateway(PaymentProvider.STRIPE)),
                new PaymentsProperties(PaymentProvider.STRIPE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Two payment gateways");
    }
}
