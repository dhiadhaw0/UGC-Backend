package com.yougc.service;

import com.yougc.dto.CreatorCollectionsDtos.CreatorListRequest;
import com.yougc.dto.CreatorCollectionsDtos.CreatorListView;
import com.yougc.dto.CreatorCollectionsDtos.FavoriteIdsView;
import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.CreatorSummaryView;
import com.yougc.entity.Creator;
import com.yougc.entity.CreatorFavorite;
import com.yougc.entity.CreatorList;
import com.yougc.entity.CreatorListMember;
import com.yougc.entity.CreatorViewing;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.ProfileMapper;
import com.yougc.repository.BookingMemberRepository;
import com.yougc.repository.CreatorFavoriteRepository;
import com.yougc.repository.CreatorListMemberRepository;
import com.yougc.repository.CreatorListRepository;
import com.yougc.repository.CreatorRepository;
import com.yougc.repository.CreatorViewingRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Découverte côté marque : favoris, listes de créateurs sauvegardées, « récemment vus » et recommandations. Tout est
 * privé à la marque (une liste d'un autre est introuvable) ; on n'y ajoute que des créateurs vérifiés.
 */
@Service
public class CreatorCollectionsService {

    static final int MAX_LISTS = 20;
    static final int MAX_LIST_MEMBERS = 200;
    static final int MAX_FAVORITES = 500;
    static final int MAX_RECENT = 20;
    static final int MAX_RECOMMENDED = 10;

    private final BrandProfileService brands;
    private final CreatorRepository creators;
    private final CreatorFavoriteRepository favorites;
    private final CreatorListRepository lists;
    private final CreatorListMemberRepository members;
    private final CreatorViewingRepository viewings;
    private final BookingMemberRepository bookingMembers;
    private final ProfileMapper mapper;
    private final Clock clock;
    private final CreatorCovers covers;

    public CreatorCollectionsService(BrandProfileService brands, CreatorRepository creators,
                                     CreatorFavoriteRepository favorites, CreatorListRepository lists,
                                     CreatorListMemberRepository members, CreatorViewingRepository viewings,
                                     BookingMemberRepository bookingMembers, ProfileMapper mapper, Clock clock,
                                     CreatorCovers covers) {
        this.brands = brands;
        this.creators = creators;
        this.favorites = favorites;
        this.lists = lists;
        this.members = members;
        this.viewings = viewings;
        this.bookingMembers = bookingMembers;
        this.mapper = mapper;
        this.clock = clock;
        this.covers = covers;
    }

    // ------------------------------------------------------------------ favoris

    @Transactional(readOnly = true)
    public PageResponse<CreatorSummaryView> favorites(UUID userId, Pageable pageable) {
        UUID brandId = brands.brandIdOf(userId);
        Page<CreatorFavorite> page = favorites.findByBrandId(brandId,
                PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), 50),
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))));
        Map<UUID, Creator> byId = creatorsById(page.stream().map(CreatorFavorite::getCreatorId).toList());
        return covers.attach(PageResponse.from(page, f -> mapper.toSummary(byId.get(f.getCreatorId()))));
    }

    @Transactional(readOnly = true)
    public FavoriteIdsView favoriteIds(UUID userId) {
        return new FavoriteIdsView(favorites.findTop1000ByBrandId(brands.brandIdOf(userId)).stream()
                .map(CreatorFavorite::getCreatorId).toList());
    }

    /** Idempotent : ajouter un favori déjà présent ne change rien. */
    @Transactional
    public void addFavorite(UUID userId, UUID creatorId) {
        UUID brandId = brands.brandIdOf(userId);
        visibleCreator(creatorId);
        if (favorites.findByBrandIdAndCreatorId(brandId, creatorId).isPresent()) {
            return;
        }
        if (favorites.countByBrandId(brandId) >= MAX_FAVORITES) {
            throw new BusinessRuleException("FAVORITE_LIMIT_REACHED", "At most " + MAX_FAVORITES + " favorites");
        }
        favorites.save(new CreatorFavorite(brandId, creatorId));
    }

    /** Idempotent : retirer un créateur qui n'est pas en favori ne change rien. */
    @Transactional
    public void removeFavorite(UUID userId, UUID creatorId) {
        favorites.findByBrandIdAndCreatorId(brands.brandIdOf(userId), creatorId)
                .ifPresent(f -> f.markDeleted(clock.instant()));
    }

    // ------------------------------------------------------------------ listes

    @Transactional(readOnly = true)
    public List<CreatorListView> lists(UUID userId) {
        List<CreatorList> all = lists.findByBrandIdOrderByNameAsc(brands.brandIdOf(userId));
        Map<UUID, Integer> counts = new HashMap<>();
        if (!all.isEmpty()) {
            for (Object[] row : members.countByLists(all.stream().map(CreatorList::getId).toList())) {
                counts.put((UUID) row[0], ((Long) row[1]).intValue());
            }
        }
        return all.stream().map(l -> view(l, counts.getOrDefault(l.getId(), 0))).toList();
    }

    @Transactional
    public CreatorListView createList(UUID userId, CreatorListRequest request) {
        UUID brandId = brands.brandIdOf(userId);
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BusinessRuleException("LIST_NAME_REQUIRED", "A list needs a name");
        }
        if (lists.countByBrandId(brandId) >= MAX_LISTS) {
            throw new BusinessRuleException("LIST_LIMIT_REACHED", "At most " + MAX_LISTS + " lists");
        }
        if (lists.existsByBrandIdAndNameIgnoreCase(brandId, name)) {
            throw new ConflictException("LIST_NAME_TAKEN", "You already have a list with this name");
        }
        return view(lists.save(new CreatorList(brandId, name)), 0);
    }

    @Transactional
    public CreatorListView renameList(UUID userId, UUID listId, CreatorListRequest request) {
        UUID brandId = brands.brandIdOf(userId);
        CreatorList list = ownList(brandId, listId);
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BusinessRuleException("LIST_NAME_REQUIRED", "A list needs a name");
        }
        if (lists.existsByBrandIdAndNameIgnoreCaseAndIdNot(brandId, name, listId)) {
            throw new ConflictException("LIST_NAME_TAKEN", "You already have a list with this name");
        }
        list.rename(name);
        lists.flush();
        return view(list, (int) members.countByListId(listId));
    }

    @Transactional
    public void deleteList(UUID userId, UUID listId) {
        CreatorList list = ownList(brands.brandIdOf(userId), listId);
        members.findByListId(listId).forEach(m -> m.markDeleted(clock.instant()));
        list.markDeleted(clock.instant());
    }

    @Transactional(readOnly = true)
    public PageResponse<CreatorSummaryView> listCreators(UUID userId, UUID listId, Pageable pageable) {
        ownList(brands.brandIdOf(userId), listId);
        Page<CreatorListMember> page = members.findByListId(listId,
                PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), 50),
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))));
        Map<UUID, Creator> byId = creatorsById(page.stream().map(CreatorListMember::getCreatorId).toList());
        return covers.attach(PageResponse.from(page, m -> mapper.toSummary(byId.get(m.getCreatorId()))));
    }

    /** Idempotent. */
    @Transactional
    public void addToList(UUID userId, UUID listId, UUID creatorId) {
        ownList(brands.brandIdOf(userId), listId);
        visibleCreator(creatorId);
        if (members.findByListIdAndCreatorId(listId, creatorId).isPresent()) {
            return;
        }
        if (members.countByListId(listId) >= MAX_LIST_MEMBERS) {
            throw new BusinessRuleException("LIST_FULL", "A list holds at most " + MAX_LIST_MEMBERS + " creators");
        }
        members.save(new CreatorListMember(listId, creatorId));
    }

    /** Idempotent. */
    @Transactional
    public void removeFromList(UUID userId, UUID listId, UUID creatorId) {
        ownList(brands.brandIdOf(userId), listId);
        members.findByListIdAndCreatorId(listId, creatorId).ifPresent(m -> m.markDeleted(clock.instant()));
    }

    // ------------------------------------------------------------------ récemment vus

    /** Note qu'un créateur a été consulté (les {@value #MAX_RECENT} derniers sont gardés). */
    @Transactional
    public void recordView(UUID userId, UUID creatorId) {
        UUID brandId = brands.brandIdOf(userId);
        visibleCreator(creatorId);
        viewings.findByBrandIdAndCreatorId(brandId, creatorId).ifPresentOrElse(
                v -> v.seenAt(clock.instant()),
                () -> viewings.save(new CreatorViewing(brandId, creatorId, clock.instant())));
        viewings.flush();
        List<CreatorViewing> all = viewings.findByBrandIdOrderByViewedAtDesc(brandId);
        for (int i = MAX_RECENT; i < all.size(); i++) {
            all.get(i).markDeleted(clock.instant());
        }
    }

    @Transactional(readOnly = true)
    public List<CreatorSummaryView> recentlyViewed(UUID userId) {
        List<UUID> ids = viewings.findByBrandIdOrderByViewedAtDesc(brands.brandIdOf(userId)).stream()
                .limit(MAX_RECENT).map(CreatorViewing::getCreatorId).toList();
        Map<UUID, Creator> byId = creatorsById(ids);
        return covers.attach(ids.stream().map(byId::get).filter(c -> c != null && c.getVerificationStatus() == VerificationStatus.VERIFIED && !c.isDeleted())
                .map(mapper::toSummary).toList());
    }

    // ------------------------------------------------------------------ recommandations

    /**
     * Règle simple et explicable : les créateurs vérifiés et disponibles, les mieux notés, dans les métiers que la marque
     * a déjà engagés, mis en favori ou consultés ; sans historique, les mieux notés tous métiers. Ni favoris ni
     * créateurs déjà engagés ne sont proposés.
     */
    @Transactional(readOnly = true)
    public List<CreatorSummaryView> recommended(UUID userId) {
        UUID brandId = brands.brandIdOf(userId);
        Set<UUID> known = new LinkedHashSet<>();
        favorites.findTop1000ByBrandId(brandId).forEach(f -> known.add(f.getCreatorId()));
        List<UUID> viewed = viewings.findByBrandIdOrderByViewedAtDesc(brandId).stream()
                .map(CreatorViewing::getCreatorId).toList();
        Set<CreativeRole> roles = EnumSet.noneOf(CreativeRole.class);
        roles.addAll(bookingMembers.rolesHiredBy(brandId));
        Set<UUID> seeds = new LinkedHashSet<>(known);
        seeds.addAll(viewed);
        creators.findAllById(seeds).forEach(c -> roles.add(c.getPrimaryRole()));

        // ceux que la marque a déjà en favori sont écartés ; les consultés restent proposables
        List<UUID> excluded = known.isEmpty() ? List.of(new UUID(0, 0)) : new ArrayList<>(known);
        PageRequest top = PageRequest.of(0, MAX_RECOMMENDED);
        List<Creator> found = roles.isEmpty() ? creators.topRated(excluded, top)
                : creators.recommendedForRoles(roles, excluded, top);
        return covers.attach(found.stream().map(mapper::toSummary).toList());
    }

    // ------------------------------------------------------------------ utilitaires

    private CreatorList ownList(UUID brandId, UUID listId) {
        return lists.findByIdAndBrandId(listId, brandId)
                .orElseThrow(() -> new ResourceNotFoundException("creator list", listId));
    }

    /** Un créateur non vérifié n'existe pas pour les autres : 404. */
    private Creator visibleCreator(UUID creatorId) {
        return creators.findById(creatorId)
                .filter(c -> c.getVerificationStatus() == VerificationStatus.VERIFIED && !c.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("creator", creatorId));
    }

    private Map<UUID, Creator> creatorsById(List<UUID> ids) {
        return creators.findAllById(ids).stream().collect(Collectors.toMap(Creator::getId, c -> c));
    }

    private static CreatorListView view(CreatorList l, int memberCount) {
        return new CreatorListView(l.getId(), l.getName(), memberCount, l.getCreatedAt());
    }
}
