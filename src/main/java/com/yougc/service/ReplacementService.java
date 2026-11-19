package com.yougc.service;

import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.service.ShortlistService.Candidate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Remplacement d'un créateur qui refuse ou laisse expirer son offre (spec section 10) : le prochain créateur de la
 * shortlist dont le Brand Fit est le plus proche, dans la limite du budget restant. L'ancien passe en REPLACED ; le
 * remplaçant est mis en file d'envoi (la cadence d'offres en masse s'applique à lui aussi).
 */
@Service
public class ReplacementService {

    private static final Logger log = LoggerFactory.getLogger(ReplacementService.class);

    private final CampaignCreatorRepository campaignCreators;
    private final ShortlistService shortlist;
    private final CampaignCreatorStateMachine machine;
    private final Clock clock;

    public ReplacementService(CampaignCreatorRepository campaignCreators, ShortlistService shortlist,
                              CampaignCreatorStateMachine machine, Clock clock) {
        this.campaignCreators = campaignCreators;
        this.shortlist = shortlist;
        this.machine = machine;
        this.clock = clock;
    }

    /**
     * @param lost créateur déjà passé en DECLINED (son prix ne compte plus dans le budget engagé)
     * @return le remplaçant, ou vide si aucun candidat ne tient dans le budget restant
     */
    @Transactional
    public Optional<CampaignCreator> replace(UgcCampaign campaign, CampaignCreator lost) {
        campaignCreators.flush();
        BigDecimal remaining = campaign.getBudgetTotal().subtract(campaignCreators.committedAmount(campaign.getId()));
        Set<UUID> engaged = campaignCreators.findByCampaignIdOrderByCreatedAtAsc(campaign.getId()).stream()
                .map(CampaignCreator::getCreatorId).collect(Collectors.toSet());
        double target = lost.getBrandFitScore().doubleValue();
        Optional<Candidate> best = shortlist.rank(campaign, engaged).stream()
                .filter(c -> c.price().compareTo(remaining) <= 0)
                .min(Comparator.comparingDouble((Candidate c) -> Math.abs(c.score() - target))
                        .thenComparing(Comparator.comparingDouble(Candidate::score).reversed())
                        .thenComparing(Candidate::price));
        if (best.isEmpty()) {
            log.info("No replacement found for creator {} on campaign {} (remaining budget {})", lost.getCreatorId(), campaign.getId(), remaining);
            return Optional.empty();
        }
        Candidate c = best.get();
        CampaignCreator replacement = campaignCreators.saveAndFlush(new CampaignCreator(campaign.getId(), c.creator().getId(),
                c.price(), c.profile().getAvgViews(), BigDecimal.valueOf(c.score()).setScale(4, RoundingMode.HALF_UP)));
        replacement.queueOffer(clock.instant());
        lost.markReplacedBy(replacement.getId());
        machine.transition(lost, CreatorCampaignStatus.REPLACED);
        campaignCreators.flush();
        return Optional.of(replacement);
    }
}
