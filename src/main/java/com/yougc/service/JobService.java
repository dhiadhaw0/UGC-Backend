package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.MarketplaceDtos.ApplicationView;
import com.yougc.dto.MarketplaceDtos.ApplyRequest;
import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.dto.MarketplaceDtos.JobRequest;
import com.yougc.dto.MarketplaceDtos.JobView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.Booking;
import com.yougc.entity.Creator;
import com.yougc.entity.JobApplication;
import com.yougc.entity.JobPost;
import com.yougc.enums.ApplicationStatus;
import com.yougc.enums.BookingSource;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.JobStatus;
import com.yougc.enums.NotificationType;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.JobApplicationRepository;
import com.yougc.repository.JobPostRepository;
import com.yougc.util.Currencies;
import com.yougc.util.PageRequests;
import com.yougc.util.SearchPatterns;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Missions ouvertes et candidatures. La marque publie une mission ; les créateurs vérifiés postulent avec un prix, un
 * délai et un message ; la marque compare, présélectionne, refuse ou retient. Retenir une candidature crée la
 * réservation directe ({@link DirectBookingService}) et ferme la mission : les autres candidats sont refusés.
 */
@Service
public class JobService {

    private static final Set<String> JOB_SORT = Set.of("createdAt", "budgetMax", "applyUntil");
    private static final Set<String> APPLICATION_SORT = Set.of("createdAt", "price");
    private static final Set<ApplicationStatus> OPEN_APPLICATION =
            Set.of(ApplicationStatus.SUBMITTED, ApplicationStatus.SHORTLISTED);

    private final JobPostRepository jobs;
    private final JobApplicationRepository applications;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final MarketplaceViews views;
    private final MarketplaceStateMachines machines;
    private final DirectBookingService directBookings;
    private final NotificationService notifications;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public JobService(JobPostRepository jobs, JobApplicationRepository applications, CreatorRepository creators,
                      BrandProfileService brands, CreatorProfileService creatorProfiles, MarketplaceViews views,
                      MarketplaceStateMachines machines, DirectBookingService directBookings,
                      NotificationService notifications, IdempotencyService idempotency, Clock clock) {
        this.jobs = jobs;
        this.applications = applications;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.views = views;
        this.machines = machines;
        this.directBookings = directBookings;
        this.notifications = notifications;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ missions (marque)

    @Transactional
    public JobView create(Actor actor, JobRequest request) {
        requireBrand(actor);
        validate(request);
        JobPost job = jobs.saveAndFlush(new JobPost(brands.brandIdOf(actor.userId()), request.title().trim(),
                request.description().trim(), request.requiredRole(), request.category(), Currencies.checkedAmount(request.budgetMin(), Currencies.PLATFORM),
                Currencies.checkedAmount(request.budgetMax(), Currencies.PLATFORM), blankToNull(request.location()), !Boolean.FALSE.equals(request.remote()),
                request.applyUntil(), request.dueDate()));
        return view(job, actor, null);
    }

    @Transactional
    public JobView update(Actor actor, UUID jobId, JobRequest request) {
        requireBrand(actor);
        validate(request);
        JobPost job = ownedLocked(actor, jobId);
        if (job.getStatus() != JobStatus.OPEN && job.getStatus() != JobStatus.CLOSED) {
            throw new ConflictException("JOB_NOT_EDITABLE", "Only an open or closed job can be edited");
        }
        job.edit(request.title().trim(), request.description().trim(), request.requiredRole(), request.category(),
                Currencies.checkedAmount(request.budgetMin(), Currencies.PLATFORM), Currencies.checkedAmount(request.budgetMax(), Currencies.PLATFORM), blankToNull(request.location()),
                !Boolean.FALSE.equals(request.remote()), request.applyUntil(), request.dueDate());
        jobs.flush();
        return view(job, actor, null);
    }

    /** Ferme les candidatures (OPEN → CLOSED) ; la marque peut encore retenir un candidat déjà reçu. */
    @Transactional
    public JobView close(Actor actor, UUID jobId) {
        return change(actor, jobId, JobStatus.CLOSED);
    }

    @Transactional
    public JobView reopen(Actor actor, UUID jobId) {
        return change(actor, jobId, JobStatus.OPEN);
    }

    /** Annule la mission : les candidatures en cours sont refusées et leurs auteurs prévenus. */
    @Transactional
    public JobView cancel(Actor actor, UUID jobId) {
        JobView view = change(actor, jobId, JobStatus.CANCELLED);
        JobPost job = jobs.findById(jobId).orElseThrow();
        applications.findByJobIdOrderByCreatedAtDesc(jobId).stream()
                .filter(a -> OPEN_APPLICATION.contains(a.getStatus()))
                .forEach(a -> reject(job, a));
        return view;
    }

    private JobView change(Actor actor, UUID jobId, JobStatus to) {
        requireBrand(actor);
        JobPost job = ownedLocked(actor, jobId);
        machines.transition(job, to);
        jobs.flush();
        return view(job, actor, null);
    }

    @Transactional(readOnly = true)
    public PageResponse<JobView> mine(Actor actor, JobStatus status, Pageable pageable) {
        requireBrand(actor);
        UUID brandId = brands.brandIdOf(actor.userId());
        Pageable safe = PageRequests.sanitize(pageable, JOB_SORT, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<JobPost> page = status == null ? jobs.findByBrandId(brandId, safe) : jobs.findByBrandIdAndStatus(brandId, status, safe);
        return page(page, actor);
    }

    // ------------------------------------------------------------------ missions (créateurs)

    /** Missions ouvertes aux candidatures (créateurs et admin) ; filtres : rôle, catégorie, texte, budget minimum. */
    @Transactional(readOnly = true)
    public PageResponse<JobView> search(Actor actor, CreativeRole role, ProductionCategory category, String q,
                                        BigDecimal minBudget, Pageable pageable) {
        LocalDate today = today();
        String like = SearchPatterns.contains(q);
        Specification<JobPost> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("status"), JobStatus.OPEN));
            p.add(cb.or(cb.isNull(root.get("applyUntil")), cb.greaterThanOrEqualTo(root.<LocalDate>get("applyUntil"), today)));
            if (role != null) {
                p.add(cb.equal(root.get("requiredRole"), role));
            }
            if (category != null) {
                p.add(cb.equal(root.get("category"), category));
            }
            if (like != null) {
                p.add(cb.or(cb.like(cb.lower(root.get("title")), like, SearchPatterns.ESCAPE),
                        cb.like(cb.lower(root.get("description")), like, SearchPatterns.ESCAPE)));
            }
            if (minBudget != null) {
                p.add(cb.or(cb.isNull(root.get("budgetMax")), cb.greaterThanOrEqualTo(root.<BigDecimal>get("budgetMax"), minBudget)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Pageable safe = PageRequests.sanitize(pageable, JOB_SORT, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        return page(jobs.findAll(spec, safe), actor);
    }

    /**
     * Historique public des missions d'une marque : ouvertes (encore dans leurs délais) et pourvues. Les missions
     * fermées ou annulées ne sont visibles que de leurs candidats ou de la marque.
     */
    @Transactional(readOnly = true)
    public PageResponse<JobView> ofBrand(Actor actor, UUID brandId, Pageable pageable) {
        brands.userIdOfBrand(brandId); // 404 si la marque n'existe pas
        LocalDate today = today();
        Specification<JobPost> spec = (root, query, cb) -> cb.and(cb.equal(root.get("brandId"), brandId),
                cb.or(cb.equal(root.get("status"), JobStatus.FILLED),
                        cb.and(cb.equal(root.get("status"), JobStatus.OPEN),
                                cb.or(cb.isNull(root.get("applyUntil")),
                                        cb.greaterThanOrEqualTo(root.<LocalDate>get("applyUntil"), today)))));
        Pageable safe = PageRequests.sanitize(pageable, JOB_SORT, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        return page(jobs.findAll(spec, safe), actor);
    }

    @Transactional(readOnly = true)
    public JobView get(Actor actor, UUID jobId) {
        JobPost job = jobs.findById(jobId).orElseThrow(() -> new ResourceNotFoundException("job", jobId));
        JobApplication mine = null;
        if (actor.isCreator()) {
            UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
            mine = applications.findByJobIdAndCreatorId(jobId, creatorId).orElse(null);
            if (job.getStatus() != JobStatus.OPEN && mine == null) {
                throw new ResourceNotFoundException("job", jobId); // une mission fermée n'est visible que de ses candidats
            }
        } else if (actor.isBrand() && !job.getBrandId().equals(brands.brandIdOf(actor.userId()))) {
            throw new ResourceNotFoundException("job", jobId);
        }
        return view(job, actor, mine);
    }

    // ------------------------------------------------------------------ candidatures (créateur)

    @Transactional
    public ApplicationView apply(Actor actor, UUID jobId, ApplyRequest request) {
        requireCreator(actor);
        Creator creator = creators.findById(creatorProfiles.creatorIdOf(actor.userId())).orElseThrow();
        if (creator.getVerificationStatus() != VerificationStatus.VERIFIED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CREATOR_NOT_VERIFIED",
                    "Only a verified creator can apply to a job");
        }
        JobPost job = jobs.findByIdForUpdate(jobId).orElseThrow(() -> new ResourceNotFoundException("job", jobId));
        if (job.getStatus() != JobStatus.OPEN || (job.getApplyUntil() != null && job.getApplyUntil().isBefore(today()))) {
            throw new ConflictException("JOB_NOT_OPEN", "This job no longer accepts applications");
        }
        if (job.getRequiredRole() != null && creator.getPrimaryRole() != job.getRequiredRole()
                && !creator.getSecondaryRoles().contains(job.getRequiredRole())) {
            throw new BusinessRuleException("ROLE_MISMATCH", "Your profile does not include the role this job asks for");
        }
        JobApplication application = applications.findByJobIdAndCreatorId(jobId, creator.getId()).orElse(null);
        if (application == null) {
            application = applications.saveAndFlush(new JobApplication(jobId, creator.getId(), Currencies.checkedAmount(request.price(), Currencies.PLATFORM),
                    request.deliveryDays(), request.message().trim()));
        } else if (application.getStatus() == ApplicationStatus.WITHDRAWN) {
            machines.transition(application, ApplicationStatus.SUBMITTED);
            application.revise(Currencies.checkedAmount(request.price(), Currencies.PLATFORM), request.deliveryDays(), request.message().trim());
            applications.flush();
        } else {
            throw new ConflictException("ALREADY_APPLIED", "You already applied to this job");
        }
        notifications.notify(brands.userIdOfBrand(job.getBrandId()), NotificationType.JOB_APPLICATION_RECEIVED,
                job.getTitle(), Map.of("jobId", jobId.toString(), "applicationId", application.getId().toString()));
        return applicationView(application, job, views.summary(creator), brandName(job));
    }

    @Transactional
    public ApplicationView withdraw(Actor actor, UUID applicationId) {
        requireCreator(actor);
        JobApplication application = applications.findByIdForUpdate(applicationId)
                .filter(a -> a.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("application", applicationId));
        machines.transition(application, ApplicationStatus.WITHDRAWN);
        applications.flush();
        return singleView(application);
    }

    /** Mes candidatures (créateur), avec le titre et l'état de la mission. */
    @Transactional(readOnly = true)
    public PageResponse<ApplicationView> mineAsCreator(Actor actor, ApplicationStatus status, Pageable pageable) {
        requireCreator(actor);
        UUID creatorId = creatorProfiles.creatorIdOf(actor.userId());
        Pageable safe = PageRequests.sanitize(pageable, APPLICATION_SORT, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        Page<JobApplication> page = status == null ? applications.findByCreatorId(creatorId, safe)
                : applications.findByCreatorIdAndStatus(creatorId, status, safe);
        Map<UUID, JobPost> byJob = jobs.findAllById(page.getContent().stream().map(JobApplication::getJobId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(JobPost::getId, Function.identity()));
        Map<UUID, String> names = views.brandNames(byJob.values().stream().map(JobPost::getBrandId).collect(Collectors.toSet()));
        MarketplaceCreatorView me = views.summary(creators.findById(creatorId).orElseThrow());
        return PageResponse.from(page, a -> {
            JobPost job = byJob.get(a.getJobId());
            return applicationView(a, job, me, names.get(job.getBrandId()));
        });
    }

    // ------------------------------------------------------------------ candidatures (marque)

    @Transactional(readOnly = true)
    public List<ApplicationView> applicationsOf(Actor actor, UUID jobId) {
        requireBrand(actor);
        JobPost job = owned(actor, jobId);
        List<JobApplication> list = applications.findByJobIdOrderByCreatedAtDesc(jobId);
        Map<UUID, MarketplaceCreatorView> byCreator = views.creatorSummaries(list.stream().map(JobApplication::getCreatorId).collect(Collectors.toSet()));
        String name = brandName(job);
        return list.stream().map(a -> applicationView(a, job, byCreator.get(a.getCreatorId()), name)).toList();
    }

    @Transactional
    public ApplicationView shortlist(Actor actor, UUID applicationId) {
        return decide(actor, applicationId, ApplicationStatus.SHORTLISTED);
    }

    @Transactional
    public ApplicationView reject(Actor actor, UUID applicationId) {
        return decide(actor, applicationId, ApplicationStatus.REJECTED);
    }

    private ApplicationView decide(Actor actor, UUID applicationId, ApplicationStatus to) {
        requireBrand(actor);
        JobApplication application = applications.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("application", applicationId));
        JobPost job = owned(actor, application.getJobId());
        if (to == ApplicationStatus.REJECTED) {
            reject(job, application);
        } else {
            machines.transition(application, to);
        }
        applications.flush();
        return singleView(application);
    }

    private void reject(JobPost job, JobApplication application) {
        machines.transition(application, ApplicationStatus.REJECTED);
        notifications.notify(creatorProfiles.userIdOfCreator(application.getCreatorId()), NotificationType.JOB_APPLICATION_REJECTED,
                job.getTitle(), Map.of("jobId", job.getId().toString(), "applicationId", application.getId().toString()));
    }

    /**
     * Retient un candidat : crée la réservation directe (idempotent : la clé est obligatoire), ferme la mission et
     * refuse les autres candidats. Le créateur est prévenu ; la marque paie ensuite depuis la réservation.
     */
    @Transactional
    public ApplicationView accept(Actor actor, UUID applicationId, String idempotencyKey) {
        requireBrand(actor);
        return idempotency.execute(actor.userId(), "job.accept", idempotencyKey, IdempotencyService.hashOf(applicationId),
                ApplicationView.class, () -> {
                    UUID jobId = applications.findById(applicationId)
                            .orElseThrow(() -> new ResourceNotFoundException("application", applicationId)).getJobId();
                    JobPost job = jobs.findByIdForUpdate(jobId).orElseThrow();
                    if (!job.getBrandId().equals(brands.brandIdOf(actor.userId()))) {
                        throw new ResourceNotFoundException("application", applicationId);
                    }
                    JobApplication application = applications.findByIdForUpdate(applicationId).orElseThrow();
                    if (job.getStatus() != JobStatus.OPEN && job.getStatus() != JobStatus.CLOSED) {
                        throw new ConflictException("JOB_NOT_HIRING", "This job is already filled or cancelled");
                    }
                    if (!OPEN_APPLICATION.contains(application.getStatus())) {
                        throw new ConflictException("APPLICATION_NOT_OPEN", "This application can no longer be accepted");
                    }
                    Creator creator = creators.findById(application.getCreatorId()).orElseThrow();
                    CreativeRole role = job.getRequiredRole() != null ? job.getRequiredRole() : creator.getPrimaryRole();
                    Booking booking = directBookings.create(job.getBrandId(), creator.getId(), role, application.getPrice(),
                            job.getTitle(), application.getDeliveryDays(), BookingSource.JOB, application.getId(), actor.userId());
                    machines.transition(application, ApplicationStatus.ACCEPTED);
                    application.linkBooking(booking.getId());
                    machines.transition(job, JobStatus.FILLED);
                    job.markHired(application.getId());
                    applications.findByJobIdAndIdNot(jobId, applicationId).stream()
                            .filter(a -> OPEN_APPLICATION.contains(a.getStatus())).forEach(a -> reject(job, a));
                    applications.flush();
                    notifications.notify(creator.getUserId(), NotificationType.JOB_APPLICATION_ACCEPTED, job.getTitle(),
                            Map.of("jobId", jobId.toString(), "applicationId", applicationId.toString(),
                                    "bookingId", booking.getId().toString()));
                    return applicationView(application, job, views.summary(creator), brandName(job));
                });
    }

    // ------------------------------------------------------------------ vues

    private PageResponse<JobView> page(Page<JobPost> page, Actor actor) {
        List<JobPost> content = page.getContent();
        Map<UUID, String> names = views.brandNames(content.stream().map(JobPost::getBrandId).collect(Collectors.toSet()));
        Map<UUID, JobApplication> mine = Map.of();
        if (actor.isCreator() && !content.isEmpty()) {
            mine = applications.findByCreatorIdAndJobIdIn(creatorProfiles.creatorIdOf(actor.userId()),
                    content.stream().map(JobPost::getId).toList()).stream()
                    .collect(Collectors.toMap(JobApplication::getJobId, Function.identity()));
        }
        Map<UUID, JobApplication> mineByJob = mine;
        return PageResponse.from(page, j -> toView(j, actor, mineByJob.get(j.getId()), names.get(j.getBrandId())));
    }

    private JobView view(JobPost job, Actor actor, JobApplication mine) {
        return toView(job, actor, mine, brandName(job));
    }

    private JobView toView(JobPost j, Actor actor, JobApplication mine, String brandName) {
        boolean owner = actor.isBrand() && j.getBrandId().equals(brands.brandIdOf(actor.userId()));
        Long count = owner || actor.isAdmin() ? applications.countActiveByJob(j.getId()) : null;
        ApplicationView myView = mine == null ? null
                : applicationView(mine, j, views.summary(creators.findById(mine.getCreatorId()).orElseThrow()), brandName);
        UUID bookingId = null;
        if ((owner || actor.isAdmin()) && j.getHiredApplicationId() != null) {
            bookingId = applications.findById(j.getHiredApplicationId()).map(JobApplication::getBookingId).orElse(null);
        }
        return new JobView(j.getId(), j.getBrandId(), brandName, j.getTitle(), j.getDescription(), j.getRequiredRole(),
                j.getCategory(), j.getBudgetMin(), j.getBudgetMax(), j.getCurrency(), j.getLocation(), j.isRemote(),
                j.getApplyUntil(), j.getDueDate(), j.getStatus(), count, myView, bookingId, j.getCreatedAt());
    }

    private ApplicationView singleView(JobApplication a) {
        JobPost job = jobs.findById(a.getJobId()).orElseThrow();
        return applicationView(a, job, views.summary(creators.findById(a.getCreatorId()).orElseThrow()), brandName(job));
    }

    private ApplicationView applicationView(JobApplication a, JobPost job, MarketplaceCreatorView creator, String brandName) {
        return new ApplicationView(a.getId(), a.getJobId(), job.getTitle(), job.getStatus(), brandName, creator,
                a.getPrice(), a.getCurrency(), a.getDeliveryDays(), a.getMessage(), a.getStatus(), a.getBookingId(),
                a.getCreatedAt());
    }

    private String brandName(JobPost job) {
        return views.brandNames(Set.of(job.getBrandId())).get(job.getBrandId());
    }

    // ------------------------------------------------------------------ contrôles

    private JobPost owned(Actor actor, UUID jobId) {
        return jobs.findById(jobId).filter(j -> j.getBrandId().equals(brands.brandIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("job", jobId));
    }

    private JobPost ownedLocked(Actor actor, UUID jobId) {
        return jobs.findByIdForUpdate(jobId).filter(j -> j.getBrandId().equals(brands.brandIdOf(actor.userId())))
                .orElseThrow(() -> new ResourceNotFoundException("job", jobId));
    }

    private void validate(JobRequest r) {
        if (r.budgetMin() != null && r.budgetMax() != null && r.budgetMin().compareTo(r.budgetMax()) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "budgetMin must not exceed budgetMax");
        }
        if (r.applyUntil() != null && r.applyUntil().isBefore(today())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "applyUntil must not be in the past");
        }
        if (r.dueDate() != null && r.applyUntil() != null && r.dueDate().isBefore(r.applyUntil())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "dueDate must not precede applyUntil");
        }
    }

    private static void requireBrand(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand can do this");
        }
    }

    private static void requireCreator(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a creator can do this");
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
