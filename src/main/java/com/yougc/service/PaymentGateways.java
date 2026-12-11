package com.yougc.service;

import com.yougc.config.PaymentsProperties;
import com.yougc.enums.PaymentProvider;
import com.yougc.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Registre des passerelles : {@link #active()} pour ouvrir un nouveau paiement ou un nouveau compte de versement,
 * {@link #forProvider} pour tout ce qui concerne un paiement ou un compte existant (annuler, rembourser, virer) : il
 * repart toujours par la passerelle qui a encaissé ou qui porte le compte.
 */
@Service
public class PaymentGateways {

    private final Map<PaymentProvider, PaymentGateway> byProvider = new EnumMap<>(PaymentProvider.class);
    private final PaymentProvider active;

    public PaymentGateways(List<PaymentGateway> gateways, PaymentsProperties props) {
        for (PaymentGateway gateway : gateways) {
            if (byProvider.put(gateway.provider(), gateway) != null) {
                throw new IllegalStateException("Two payment gateways are registered for " + gateway.provider());
            }
        }
        if (!byProvider.containsKey(props.provider())) {
            throw new IllegalStateException("PAYMENTS_PROVIDER=" + props.provider()
                    + " has no gateway adapter (available: " + byProvider.keySet() + ")");
        }
        this.active = props.provider();
    }

    /** Passerelle des nouveaux paiements et comptes de versement. */
    public PaymentGateway active() {
        return byProvider.get(active);
    }

    public PaymentGateway forProvider(PaymentProvider provider) {
        PaymentGateway gateway = byProvider.get(provider);
        if (gateway == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENTS_NOT_CONFIGURED",
                    "The payment provider " + provider + " is not available");
        }
        return gateway;
    }
}
