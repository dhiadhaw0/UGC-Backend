package com.yougc.listener;

import com.yougc.event.PaymentEvents.EscrowReleasedEvent;
import com.yougc.event.PaymentEvents.PaymentEscrowedEvent;
import com.yougc.event.PaymentEvents.PaymentRefundedEvent;
import com.yougc.event.UgcEvents.CampaignEscrowReleasedEvent;
import com.yougc.event.UgcEvents.CampaignFundedEvent;
import com.yougc.event.UgcEvents.CampaignPaymentRefundedEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Métriques métier des paiements (bookings et campagnes UGC) : {@code yougc.payments{event, scope}} et le montant
 * remboursé. Sans identifiant ni donnée personnelle dans les étiquettes (faible cardinalité).
 */
@Component
public class MetricsListener {

    private final MeterRegistry metrics;

    public MetricsListener(MeterRegistry metrics) {
        this.metrics = metrics;
    }

    @EventListener
    public void onEscrowed(PaymentEscrowedEvent e) {
        count("escrowed", "booking");
    }

    @EventListener
    public void onFunded(CampaignFundedEvent e) {
        count("escrowed", "campaign");
    }

    @EventListener
    public void onReleased(EscrowReleasedEvent e) {
        count("released", "booking");
    }

    @EventListener
    public void onCampaignReleased(CampaignEscrowReleasedEvent e) {
        count("released", "campaign");
    }

    @EventListener
    public void onRefunded(PaymentRefundedEvent e) {
        count("refunded", "booking");
        metrics.summary("yougc.payments.refunded.amount", "scope", "booking").record(e.amount().doubleValue());
    }

    @EventListener
    public void onCampaignRefunded(CampaignPaymentRefundedEvent e) {
        count("refunded", "campaign");
        metrics.summary("yougc.payments.refunded.amount", "scope", "campaign").record(e.amount().doubleValue());
    }

    private void count(String event, String scope) {
        metrics.counter("yougc.payments", "event", event, "scope", scope).increment();
    }
}
