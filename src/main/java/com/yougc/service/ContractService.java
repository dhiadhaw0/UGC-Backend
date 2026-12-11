package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.ContractDtos.ContractCreateRequest;
import com.yougc.dto.ContractDtos.ContractDeclineRequest;
import com.yougc.dto.ContractDtos.ContractSignRequest;
import com.yougc.dto.ContractDtos.ContractSignatureView;
import com.yougc.dto.ContractDtos.ContractSummaryView;
import com.yougc.dto.ContractDtos.ContractTerms;
import com.yougc.dto.ContractDtos.ContractView;
import com.yougc.entity.Booking;
import com.yougc.entity.BookingContract;
import com.yougc.entity.BookingMember;
import com.yougc.entity.ContractSignature;
import com.yougc.entity.ContractTemplate;
import com.yougc.entity.Creator;
import com.yougc.enums.ContractStatus;
import com.yougc.enums.NotificationType;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BookingContractRepository;
import com.yougc.repository.ContractSignatureRepository;
import com.yougc.repository.ContractTemplateRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.service.ProjectAccess.Ctx;
import com.yougc.util.ContractRenderer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Contrats de cession des droits d'utilisation entre la marque d'une réservation et chacun de ses créateurs.
 * <p>La marque prépare un brouillon depuis un modèle, puis le <b>propose</b> en le signant : le texte est alors gelé et
 * son empreinte SHA-256 enregistrée. Le créateur le <b>signe</b> (la signature vérifie que le contenu n'a pas changé) ou
 * le <b>refuse</b> avec un motif. Une modification = un nouveau contrat (version suivante). La signature est une
 * acceptation électronique simple, pas une signature qualifiée.</p>
 */
@Service
public class ContractService {

    private final ProjectAccess access;
    private final BookingContractRepository contracts;
    private final ContractSignatureRepository signatures;
    private final ContractTemplateRepository templates;
    private final CreatorRepository creators;
    private final BrandProfileService brands;
    private final CreatorProfileService creatorProfiles;
    private final NotificationService notifications;
    private final Clock clock;

    public ContractService(ProjectAccess access, BookingContractRepository contracts, ContractSignatureRepository signatures,
                           ContractTemplateRepository templates, CreatorRepository creators, BrandProfileService brands,
                           CreatorProfileService creatorProfiles, NotificationService notifications, Clock clock) {
        this.access = access;
        this.contracts = contracts;
        this.signatures = signatures;
        this.templates = templates;
        this.creators = creators;
        this.brands = brands;
        this.creatorProfiles = creatorProfiles;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public List<ContractSummaryView> list(Actor actor, UUID bookingId) {
        access.reader(actor, bookingId);
        List<BookingContract> list = visible(actor, bookingId);
        Map<UUID, List<ContractSignature>> sigs = signatures.findByContractIdIn(list.stream().map(BookingContract::getId).toList())
                .stream().collect(Collectors.groupingBy(ContractSignature::getContractId));
        Map<UUID, String> names = names(list);
        return list.stream().map(c -> {
            List<ContractSignature> s = sigs.getOrDefault(c.getId(), List.of());
            return new ContractSummaryView(c.getId(), c.getCreatorId(), names.get(c.getCreatorId()), c.getTitle(), c.getStatus(),
                    c.getVersion(), s.stream().anyMatch(x -> "BRAND".equals(x.getRole())),
                    s.stream().anyMatch(x -> "CREATOR".equals(x.getRole())), c.getProposedAt(), c.getCreatedAt());
        }).toList();
    }

    @Transactional(readOnly = true)
    public ContractView get(Actor actor, UUID bookingId, UUID contractId) {
        access.reader(actor, bookingId);
        return view(visibleOne(actor, bookingId, contractId));
    }

    // ------------------------------------------------------------------ brouillon (marque)

    @Transactional
    public ContractView create(Actor actor, UUID bookingId, ContractCreateRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        requireBrand(ctx);
        BookingMember member = access.acceptedMembers(bookingId).stream()
                .filter(m -> m.getCreatorId().equals(request.creatorId())).findFirst()
                .orElseThrow(() -> new BusinessRuleException("CREATOR_NOT_IN_TEAM", "A contract can only be made with an accepted member of the team"));
        ContractTemplate template = templates.findById(request.templateId()).filter(ContractTemplate::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("contract template", request.templateId()));
        contracts.findByBookingIdAndCreatorIdOrderByCreatedAtDesc(bookingId, request.creatorId()).stream()
                .filter(c -> c.getStatus() == ContractStatus.DRAFT || c.getStatus() == ContractStatus.PROPOSED
                        || c.getStatus() == ContractStatus.SIGNED)
                .findFirst().ifPresent(c -> {
                    throw new ConflictException(c.getStatus() == ContractStatus.SIGNED ? "CONTRACT_ALREADY_SIGNED" : "CONTRACT_ALREADY_EXISTS",
                            "A contract is already " + c.getStatus() + " for this creator: withdraw or finish it first");
                });
        checkTerms(request.terms());
        BookingContract c = new BookingContract(bookingId, request.creatorId(), template.getId(), template.getLanguage(),
                member.getRate(), ctx.booking().getCurrency(), (int) contracts.countByBookingIdAndCreatorId(bookingId, request.creatorId()) + 1,
                actor.userId());
        apply(c, template, request.terms(), ctx.booking(), LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        contracts.save(c);
        return view(c);
    }

    @Transactional
    public ContractView update(Actor actor, UUID bookingId, UUID contractId, ContractTerms terms) {
        Ctx ctx = access.writer(actor, bookingId);
        requireBrand(ctx);
        BookingContract c = own(bookingId, contractId);
        requireStatus(c, ContractStatus.DRAFT);
        checkTerms(terms);
        ContractTemplate template = templates.findById(c.getTemplateId())
                .orElseThrow(() -> new ResourceNotFoundException("contract template", c.getTemplateId()));
        apply(c, template, terms, ctx.booking(), LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        contracts.flush();
        return view(c);
    }

    @Transactional
    public void delete(Actor actor, UUID bookingId, UUID contractId) {
        Ctx ctx = access.writer(actor, bookingId);
        requireBrand(ctx);
        BookingContract c = own(bookingId, contractId);
        requireStatus(c, ContractStatus.DRAFT);
        c.markDeleted(clock.instant());
    }

    // ------------------------------------------------------------------ cycle de signature

    /** La marque signe et propose : le texte est rendu une dernière fois (avec la date), puis gelé avec son empreinte. */
    @Transactional
    public ContractView propose(Actor actor, UUID bookingId, UUID contractId, ContractSignRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        requireBrand(ctx);
        requireAccepted(request);
        BookingContract c = own(bookingId, contractId);
        requireStatus(c, ContractStatus.DRAFT);
        ContractTemplate template = templates.findById(c.getTemplateId())
                .orElseThrow(() -> new ResourceNotFoundException("contract template", c.getTemplateId()));
        Instant now = clock.instant();
        String finalBody = render(c, template, ctx.booking(), LocalDate.ofInstant(now, ZoneOffset.UTC));
        c.editDraft(c.getTitle(), finalBody, c.getUsageScopes(), c.getTerritoryCodes(), c.isPerpetual(), c.getUsageMonths(),
                c.getExclusivityMonths(), c.getExclusivityNote());
        String hash = ContractRenderer.sha256(canonical(c));
        c.propose(finalBody, hash, now);
        signatures.save(new ContractSignature(c.getId(), actor.userId(), "BRAND", request.signedName().trim(), hash, now));
        contracts.flush();
        notifications.notify(creatorProfiles.userIdOfCreator(c.getCreatorId()), NotificationType.CONTRACT_PROPOSED, c.getTitle(),
                payload(bookingId, c.getId()));
        return view(c);
    }

    @Transactional
    public ContractView withdraw(Actor actor, UUID bookingId, UUID contractId) {
        Ctx ctx = access.writer(actor, bookingId);
        requireBrand(ctx);
        BookingContract c = own(bookingId, contractId);
        requireStatus(c, ContractStatus.PROPOSED);
        c.applyStatus(ContractStatus.WITHDRAWN);
        contracts.flush();
        return view(c);
    }

    /** Le créateur signe : on revérifie que le contenu gelé n'a pas changé depuis la proposition. */
    @Transactional
    public ContractView sign(Actor actor, UUID bookingId, UUID contractId, ContractSignRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        requireCreator(ctx);
        requireAccepted(request);
        BookingContract c = mine(ctx, bookingId, contractId);
        requireStatus(c, ContractStatus.PROPOSED);
        String hash = ContractRenderer.sha256(canonical(c));
        if (!hash.equals(c.getContentHash())) {
            throw new ConflictException("CONTRACT_TAMPERED", "The contract content no longer matches what the brand signed");
        }
        Instant now = clock.instant();
        signatures.save(new ContractSignature(c.getId(), actor.userId(), "CREATOR", request.signedName().trim(), hash, now));
        c.applyStatus(ContractStatus.SIGNED);
        contracts.flush();
        notifications.notify(brands.userIdOfBrand(ctx.booking().getBrandId()), NotificationType.CONTRACT_SIGNED, c.getTitle(),
                payload(bookingId, c.getId()));
        return view(c);
    }

    @Transactional
    public ContractView decline(Actor actor, UUID bookingId, UUID contractId, ContractDeclineRequest request) {
        Ctx ctx = access.writer(actor, bookingId);
        requireCreator(ctx);
        BookingContract c = mine(ctx, bookingId, contractId);
        requireStatus(c, ContractStatus.PROPOSED);
        c.decline(request.reason().trim(), clock.instant());
        contracts.flush();
        notifications.notify(brands.userIdOfBrand(ctx.booking().getBrandId()), NotificationType.CONTRACT_DECLINED, c.getTitle(),
                payload(bookingId, c.getId()));
        return view(c);
    }

    // ------------------------------------------------------------------ PDF

    public record Pdf(byte[] bytes, String filename) {
    }

    @Transactional(readOnly = true)
    public Pdf pdf(Actor actor, UUID bookingId, UUID contractId) {
        access.reader(actor, bookingId);
        ContractView v = view(visibleOne(actor, bookingId, contractId));
        return new Pdf(ContractPdf.render(v), "contrat-v" + v.version() + "-" + v.id().toString().substring(0, 8) + ".pdf");
    }

    // ------------------------------------------------------------------ utilitaires

    private List<BookingContract> visible(Actor actor, UUID bookingId) {
        if (actor.isCreator()) {
            return contracts.findByBookingIdAndCreatorIdOrderByCreatedAtDesc(bookingId, creatorProfiles.creatorIdOf(actor.userId()));
        }
        return contracts.findByBookingIdOrderByCreatedAtDesc(bookingId);
    }

    /** Un créateur ne voit que ses contrats (404 pour ceux des autres) ; la marque et l'admin voient tout. */
    private BookingContract visibleOne(Actor actor, UUID bookingId, UUID contractId) {
        BookingContract c = own(bookingId, contractId);
        if (actor.isCreator() && !c.getCreatorId().equals(creatorProfiles.creatorIdOf(actor.userId()))) {
            throw new ResourceNotFoundException("contract", contractId);
        }
        return c;
    }

    private BookingContract own(UUID bookingId, UUID contractId) {
        return contracts.findByIdAndBookingId(contractId, bookingId).orElseThrow(() -> new ResourceNotFoundException("contract", contractId));
    }

    private BookingContract mine(Ctx ctx, UUID bookingId, UUID contractId) {
        BookingContract c = own(bookingId, contractId);
        if (!c.getCreatorId().equals(ctx.creatorId())) {
            throw new ResourceNotFoundException("contract", contractId);
        }
        return c;
    }

    private static void requireBrand(Ctx ctx) {
        if (!ctx.brand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the brand can do this");
        }
    }

    private static void requireCreator(Ctx ctx) {
        if (ctx.brand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "Only the creator concerned can do this");
        }
    }

    private static void requireAccepted(ContractSignRequest request) {
        if (!Boolean.TRUE.equals(request.accepted())) {
            throw new BusinessRuleException("ACCEPTANCE_REQUIRED", "You must explicitly accept the contract to sign it");
        }
    }

    private static void requireStatus(BookingContract c, ContractStatus expected) {
        if (c.getStatus() != expected) {
            throw new ConflictException("INVALID_CONTRACT_STATE", "This contract is " + c.getStatus() + ": the action does not apply");
        }
    }

    private static void checkTerms(ContractTerms t) {
        if (!t.perpetual() && t.usageMonths() == null) {
            throw new BusinessRuleException("USAGE_DURATION_REQUIRED", "Give a duration in months, or mark the right as perpetual");
        }
        if (t.territoryCodes() != null && t.territoryCodes().stream().distinct().count() != t.territoryCodes().size()) {
            throw new BusinessRuleException("DUPLICATE_TERRITORY", "A country is listed twice");
        }
    }

    private void apply(BookingContract c, ContractTemplate template, ContractTerms terms, Booking booking, LocalDate date) {
        List<String> codes = terms.territoryCodes() == null ? List.of() : terms.territoryCodes();
        c.editDraft(template.getTitle(), "", EnumSet.copyOf(terms.usageScopes()), codes.isEmpty() ? null : String.join(",", codes),
                terms.perpetual(), terms.usageMonths(), terms.exclusivityMonths(),
                terms.exclusivityNote() == null || terms.exclusivityNote().isBlank() ? null : terms.exclusivityNote().trim());
        c.editDraft(template.getTitle(), render(c, template, booking, date), c.getUsageScopes(), c.getTerritoryCodes(),
                c.isPerpetual(), c.getUsageMonths(), c.getExclusivityMonths(), c.getExclusivityNote());
    }

    private String render(BookingContract c, ContractTemplate template, Booking booking, LocalDate date) {
        String creatorName = creators.findById(c.getCreatorId()).map(Creator::getDisplayName).orElse("");
        String bookingTitle = booking.getTitle() == null || booking.getTitle().isBlank()
                ? ("en".equals(c.getLanguage()) ? "Project " : "Projet ") + booking.getId().toString().substring(0, 8) : booking.getTitle();
        return ContractRenderer.render(template.getBody(), new ContractRenderer.Terms(c.getLanguage(),
                brands.nameOfBrand(booking.getBrandId()), creatorName, bookingTitle, c.getUsageScopes(), codesOf(c),
                c.isPerpetual(), c.getUsageMonths(), c.getExclusivityMonths(), c.getExclusivityNote(), c.getFee(), c.getCurrency(), date));
    }

    private static List<String> codesOf(BookingContract c) {
        return c.getTerritoryCodes() == null || c.getTerritoryCodes().isBlank() ? List.of() : Arrays.asList(c.getTerritoryCodes().split(","));
    }

    private static String canonical(BookingContract c) {
        return ContractRenderer.canonical(c.getBookingId().toString(), c.getCreatorId().toString(), c.getVersion(), c.getUsageScopes(),
                codesOf(c), c.isPerpetual(), c.getUsageMonths(), c.getExclusivityMonths(), c.getExclusivityNote(), c.getFee(),
                c.getCurrency(), c.getTitle(), c.getBody());
    }

    private Map<UUID, String> names(List<BookingContract> list) {
        return creators.findAllById(list.stream().map(BookingContract::getCreatorId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Creator::getId, Creator::getDisplayName));
    }

    private ContractView view(BookingContract c) {
        List<ContractSignatureView> sigs = signatures.findByContractIdOrderBySignedAtAsc(c.getId()).stream()
                .map(s -> new ContractSignatureView(s.getRole(), s.getSignedName(), s.getSignedAt())).toList();
        List<String> codes = codesOf(c);
        return new ContractView(c.getId(), c.getBookingId(), c.getCreatorId(), names(List.of(c)).get(c.getCreatorId()), c.getTemplateId(),
                c.getLanguage(), c.getTitle(), c.getBody(), c.getUsageScopes(), codes, codes.isEmpty(), c.isPerpetual(),
                c.getUsageMonths(), c.getExclusivityMonths(), c.getExclusivityNote(), c.getFee(), c.getCurrency(), c.getStatus(),
                c.getVersion(), c.getContentHash(), c.getProposedAt(), c.getDeclineReason(), c.getDeclinedAt(), sigs, c.getCreatedAt());
    }

    private static Map<String, Object> payload(UUID bookingId, UUID contractId) {
        return Map.of("bookingId", bookingId.toString(), "contractId", contractId.toString());
    }
}
