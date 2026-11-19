package com.yougc.util;

import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCreatorProfile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Entités → données envoyées au modèle. Le créateur est identifié par son seul identifiant technique : ni nom, ni
 * pseudonyme, ni coordonnées ne quittent le backend.
 */
public final class UgcFeatures {

    public static final String KIND = "UGC_CAMPAIGN";

    private UgcFeatures() {
    }

    public static ScoreContext contextOf(UgcCampaign campaign) {
        return new ScoreContext(KIND, lower(campaign.getProductType()), lower(campaign.getTone()),
                List.copyOf(campaign.getTargetCountries()), List.copyOf(campaign.getPlatforms()));
    }

    /** Listes triées : deux appels sur les mêmes données donnent exactement la même requête (clé de cache stable). */
    public static CreatorFeatures featuresOf(Creator creator, UgcCreatorProfile profile, Collection<String> categories,
                                             Collection<String> toneTags, double ratingAvg) {
        return new CreatorFeatures(creator.getId().toString(), sorted(categories), sorted(toneTags),
                new TreeMap<>(profile.getAudienceGeo()), profile.getEngagementRate().doubleValue(),
                profile.getPerformanceScore().doubleValue(), profile.getReliabilityScore().doubleValue(), ratingAvg,
                creator.getRatingCount(), profile.getAvgViews(), profile.getPricePerVideo().doubleValue());
    }

    private static List<String> sorted(Collection<String> values) {
        List<String> out = new ArrayList<>(values);
        out.sort(Comparator.naturalOrder());
        return out;
    }

    private static String lower(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }
}
