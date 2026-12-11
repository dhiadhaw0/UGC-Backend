package com.yougc.service;

import com.yougc.entity.Creator;
import com.yougc.enums.CreatorBadge;
import com.yougc.enums.VerificationStatus;
import com.yougc.repository.CreatorRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;

/**
 * Recopie les badges calculés par {@link BadgePolicy} dans {@code creator_badges} pour que la recherche puisse les
 * filtrer. La page du profil recalcule toujours à la lecture : seul le filtre est « à retardement » (période du job).
 */
@Service
public class BadgeRefreshService {

    static final int BATCH = 200;

    private final CreatorRepository creators;
    private final CreatorEnrichmentService enrichment;

    public BadgeRefreshService(CreatorRepository creators, CreatorEnrichmentService enrichment) {
        this.creators = creators;
        this.enrichment = enrichment;
    }

    /** Recalcule les badges de tous les créateurs vérifiés (et efface ceux des autres) ; renvoie le nombre traité. */
    @Transactional
    public int refreshAll() {
        int done = 0;
        for (int page = 0;; page++) {
            Page<Creator> batch = creators.findAll(PageRequest.of(page, BATCH, org.springframework.data.domain.Sort.by("id")));
            batch.forEach(this::refresh);
            done += batch.getNumberOfElements();
            if (!batch.hasNext()) {
                return done;
            }
        }
    }

    /** Recalcule les badges d'un créateur. */
    @Transactional
    public void refresh(Creator creator) {
        Set<CreatorBadge> computed = EnumSet.noneOf(CreatorBadge.class);
        if (creator.getVerificationStatus() == VerificationStatus.VERIFIED && !creator.isDeleted()) {
            computed.addAll(enrichment.badgesOf(creator));
        }
        creator.replaceBadges(computed);
    }
}
