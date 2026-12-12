package com.yougc.listener;

import com.yougc.event.PaymentEvents.EscrowReleasedEvent;
import com.yougc.event.PaymentEvents.GratuityPaidEvent;
import com.yougc.event.UgcEvents.CampaignEscrowReleasedEvent;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.service.InvoiceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Émet factures et relevés une fois la libération VALIDÉE (après commit) : une émission qui échoue ne remet jamais en
 * cause un transfert déjà fait ; {@code InvoiceBackfillJob} rattrape les oublis.
 */
@Component
public class InvoiceListener {

    private static final Logger log = LoggerFactory.getLogger(InvoiceListener.class);

    private final InvoiceService invoices;
    private final PaymentSplitRepository splits;

    public InvoiceListener(InvoiceService invoices, PaymentSplitRepository splits) {
        this.invoices = invoices;
        this.splits = splits;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRelease(EscrowReleasedEvent event) {
        issue(event.paymentId(), event.creatorId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCampaignRelease(CampaignEscrowReleasedEvent event) {
        issue(event.paymentId(), event.creatorId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onGratuityPaid(GratuityPaidEvent event) {
        issue(event.paymentId(), event.creatorId());
    }

    private void issue(UUID paymentId, UUID creatorId) {
        try {
            splits.findByPaymentIdAndCreatorId(paymentId, creatorId).ifPresent(s -> invoices.issueForSplit(s.getId()));
        } catch (RuntimeException e) {
            log.warn("Could not issue the invoice documents of payment {}: {}", paymentId, e.toString());
        }
    }
}
