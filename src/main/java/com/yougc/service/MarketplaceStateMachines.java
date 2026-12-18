package com.yougc.service;

import com.yougc.entity.Gig;
import com.yougc.entity.JobApplication;
import com.yougc.entity.JobPost;
import com.yougc.entity.Quote;
import com.yougc.enums.ApplicationStatus;
import com.yougc.enums.GigStatus;
import com.yougc.enums.JobStatus;
import com.yougc.enums.QuoteStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Seule classe autorisée à changer le statut d'une mission, d'une candidature, d'un service au forfait ou d'un devis.
 * <pre>
 * Mission      OPEN ⇄ CLOSED ; OPEN | CLOSED → FILLED (embauche) | CANCELLED
 * Candidature  SUBMITTED ⇄ SHORTLISTED ; → ACCEPTED | REJECTED ; SUBMITTED | SHORTLISTED → WITHDRAWN ; WITHDRAWN → SUBMITTED
 * Service      DRAFT → ACTIVE ⇄ PAUSED ; DRAFT | ACTIVE | PAUSED → ARCHIVED
 * Devis        REQUESTED → OFFERED ⇄ (nouvelle offre) ; OFFERED → ACCEPTED | EXPIRED ; REQUESTED | OFFERED → DECLINED | WITHDRAWN
 * </pre>
 * Chaque transition écrit une ligne dans {@code marketplace_status_history} (ajout seul), dans la transaction de l'appelant :
 * si le changement est annulé, la ligne l'est aussi. La ligne ne dit pas qui a agi : la classe ne connaît que l'entité.
 */
@Component
public class MarketplaceStateMachines {

    private final JdbcClient jdbc;

    public MarketplaceStateMachines(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final Map<JobStatus, Set<JobStatus>> JOBS = Map.of(
            JobStatus.OPEN, Set.of(JobStatus.CLOSED, JobStatus.FILLED, JobStatus.CANCELLED),
            JobStatus.CLOSED, Set.of(JobStatus.OPEN, JobStatus.FILLED, JobStatus.CANCELLED),
            JobStatus.FILLED, Set.of(),
            JobStatus.CANCELLED, Set.of());

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> APPLICATIONS = Map.of(
            ApplicationStatus.SUBMITTED, Set.of(ApplicationStatus.SHORTLISTED, ApplicationStatus.ACCEPTED,
                    ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN),
            ApplicationStatus.SHORTLISTED, Set.of(ApplicationStatus.SUBMITTED, ApplicationStatus.ACCEPTED,
                    ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN),
            ApplicationStatus.ACCEPTED, Set.of(),
            ApplicationStatus.REJECTED, Set.of(),
            ApplicationStatus.WITHDRAWN, Set.of(ApplicationStatus.SUBMITTED));

    private static final Map<GigStatus, Set<GigStatus>> GIGS = Map.of(
            GigStatus.DRAFT, Set.of(GigStatus.ACTIVE, GigStatus.ARCHIVED),
            GigStatus.ACTIVE, Set.of(GigStatus.PAUSED, GigStatus.ARCHIVED),
            GigStatus.PAUSED, Set.of(GigStatus.ACTIVE, GigStatus.ARCHIVED),
            GigStatus.ARCHIVED, Set.of());

    private static final Map<QuoteStatus, Set<QuoteStatus>> QUOTES = Map.of(
            QuoteStatus.REQUESTED, Set.of(QuoteStatus.OFFERED, QuoteStatus.DECLINED, QuoteStatus.WITHDRAWN),
            QuoteStatus.OFFERED, Set.of(QuoteStatus.OFFERED, QuoteStatus.ACCEPTED, QuoteStatus.DECLINED,
                    QuoteStatus.WITHDRAWN, QuoteStatus.EXPIRED),
            QuoteStatus.ACCEPTED, Set.of(),
            QuoteStatus.DECLINED, Set.of(),
            QuoteStatus.WITHDRAWN, Set.of(),
            QuoteStatus.EXPIRED, Set.of());

    public boolean canTransition(JobStatus from, JobStatus to) {
        return JOBS.getOrDefault(from, Set.of()).contains(to);
    }

    public boolean canTransition(ApplicationStatus from, ApplicationStatus to) {
        return APPLICATIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public boolean canTransition(GigStatus from, GigStatus to) {
        return GIGS.getOrDefault(from, Set.of()).contains(to);
    }

    public boolean canTransition(QuoteStatus from, QuoteStatus to) {
        return QUOTES.getOrDefault(from, Set.of()).contains(to);
    }

    public void transition(JobPost job, JobStatus to) {
        if (!canTransition(job.getStatus(), to)) {
            throw new IllegalStateTransitionException("JobPost", job.getStatus(), to);
        }
        JobStatus from = job.getStatus();
        job.applyStatus(to);
        record("JOB", job.getId(), from, to);
    }

    public void transition(JobApplication application, ApplicationStatus to) {
        if (!canTransition(application.getStatus(), to)) {
            throw new IllegalStateTransitionException("JobApplication", application.getStatus(), to);
        }
        ApplicationStatus from = application.getStatus();
        application.applyStatus(to);
        record("APPLICATION", application.getId(), from, to);
    }

    public void transition(Gig gig, GigStatus to) {
        if (!canTransition(gig.getStatus(), to)) {
            throw new IllegalStateTransitionException("Gig", gig.getStatus(), to);
        }
        GigStatus from = gig.getStatus();
        gig.applyStatus(to);
        record("GIG", gig.getId(), from, to);
    }

    public void transition(Quote quote, QuoteStatus to) {
        if (!canTransition(quote.getStatus(), to)) {
            throw new IllegalStateTransitionException("Quote", quote.getStatus(), to);
        }
        QuoteStatus from = quote.getStatus();
        quote.applyStatus(to);
        record("QUOTE", quote.getId(), from, to);
    }

    private void record(String entityType, UUID entityId, Enum<?> from, Enum<?> to) {
        if (entityId == null) {
            return; // entité pas encore enregistrée : rien à historiser
        }
        jdbc.sql("""
                        INSERT INTO marketplace_status_history (entity_type, entity_id, from_status, to_status)
                        VALUES (:type, :id, :from, :to)""")
                .param("type", entityType).param("id", entityId).param("from", from.name()).param("to", to.name()).update();
    }
}
