package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.AiDtos;
import com.yougc.dto.UgcDtos.BriefDeliverable;
import com.yougc.dto.UgcDtos.BriefUpdate;
import com.yougc.dto.UgcDtos.BriefView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.UgcBrief;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.UgcBriefSource;
import com.yougc.exception.AiRejectedException;
import com.yougc.exception.AiUnavailableException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.UgcMapper;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.UgcBriefRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brief créatif d'une campagne. Sans service IA (phase 8), le brief est généré par un modèle de texte déterministe
 * à partir des réponses de l'assistant ; la marque peut ensuite le réécrire. Il n'est plus modifiable une fois les
 * premières offres envoyées (les créateurs ont répondu à un brief précis).
 */
@Service
public class UgcBriefService {

    static final String TEMPLATE_VERSION = "template-v1";

    private static final Logger log = LoggerFactory.getLogger(UgcBriefService.class);

    private final UgcBriefRepository briefs;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcCampaignService campaigns;
    private final UgcMapper mapper;
    private final AiFeatureFlag aiFlag;
    private final AiBriefClient aiBrief;
    private final AiPredictionLogger predictionLog;

    public UgcBriefService(UgcBriefRepository briefs, CampaignCreatorRepository campaignCreators, UgcCampaignService campaigns,
                           UgcMapper mapper, AiFeatureFlag aiFlag, AiBriefClient aiBrief, AiPredictionLogger predictionLog) {
        this.briefs = briefs;
        this.campaignCreators = campaignCreators;
        this.campaigns = campaigns;
        this.mapper = mapper;
        this.aiFlag = aiFlag;
        this.aiBrief = aiBrief;
        this.predictionLog = predictionLog;
    }

    @Transactional(readOnly = true)
    public BriefView get(Actor actor, UUID campaignId) {
        campaigns.brandCampaign(actor, campaignId);
        return mapper.toView(briefs.findByCampaignId(campaignId).orElseThrow(() -> new ResourceNotFoundException("brief of campaign", campaignId)));
    }

    /** POST /brief/generate : (re)génère le brief à partir de la campagne. */
    @Transactional
    public BriefView generate(Actor actor, UUID campaignId) {
        UgcCampaign campaign = campaigns.lockedBrandCampaign(actor, campaignId);
        requireEditable(campaign);
        UgcBrief brief = briefs.findByCampaignId(campaignId).orElseGet(() -> new UgcBrief(campaignId));
        AiDtos.BriefResponse ai = aiFlag.enabled() ? askAi(campaign) : null;
        if (ai != null) {
            brief.write(ai.text().trim(), truncate(ai.tone() == null || ai.tone().isBlank() ? campaign.getTone() : ai.tone(), 50),
                    ai.guidelines(), fromAi(ai.deliverables()), UgcBriefSource.AI, ai.modelVersion());
        } else {
            brief.write(text(campaign), campaign.getTone(), guidelines(campaign), deliverables(campaign), UgcBriefSource.MANUAL, TEMPLATE_VERSION);
        }
        return mapper.toView(briefs.saveAndFlush(brief));
    }

    /** Brief du service IA (LLM) ; en cas de panne ou de refus : null, et le modèle de texte prend le relais. */
    private AiDtos.BriefResponse askAi(UgcCampaign c) {
        AiDtos.BriefRequest request = new AiDtos.BriefRequest(c.getObjective().name(), c.getProductType(), c.getProductDescription(),
                List.copyOf(c.getTargetCountries()), List.copyOf(c.getFormats()), List.copyOf(c.getPlatforms()),
                c.getBudgetTotal().doubleValue(), c.getTone(), "fr");
        long started = System.nanoTime();
        try {
            AiDtos.BriefResponse response = aiBrief.generate(request);
            predictionLog.log(List.of(new AiPredictionLogger.Entry("BRIEF", UgcScoringService.SOURCE_AI, response.modelVersion(), c.getId(),
                    null, request, null, (int) ((System.nanoTime() - started) / 1_000_000))));
            return response;
        } catch (AiUnavailableException | AiRejectedException e) {
            log.warn("AI brief unavailable for campaign {}, using the text template: {}", c.getId(), e.getMessage());
            predictionLog.log(List.of(new AiPredictionLogger.Entry("BRIEF", UgcScoringService.SOURCE_RULES, TEMPLATE_VERSION, c.getId(),
                    null, request, null, null)));
            return null;
        }
    }

    private static List<Map<String, Object>> fromAi(List<AiDtos.BriefDeliverable> deliverables) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiDtos.BriefDeliverable d : deliverables == null ? List.<AiDtos.BriefDeliverable>of() : deliverables) {
            if (d == null || d.format() == null || d.format().isBlank() || d.count() < 1) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("format", truncate(d.format().trim(), 50));
            m.put("count", d.count());
            if (d.durationSeconds() != null && d.durationSeconds() > 0) {
                m.put("durationSeconds", d.durationSeconds());
            }
            if (d.platform() != null && java.util.Arrays.stream(com.yougc.enums.SocialPlatform.values()).anyMatch(p -> p.name().equals(d.platform()))) {
                m.put("platform", d.platform());
            }
            out.add(m);
        }
        return out;
    }

    private static String truncate(String value, int max) {
        return value == null ? null : value.length() <= max ? value : value.substring(0, max);
    }

    /** PUT /brief : brief écrit ou corrigé par la marque. */
    @Transactional
    public BriefView update(Actor actor, UUID campaignId, BriefUpdate request) {
        UgcCampaign campaign = campaigns.lockedBrandCampaign(actor, campaignId);
        requireEditable(campaign);
        UgcBrief brief = briefs.findByCampaignId(campaignId).orElseGet(() -> new UgcBrief(campaignId));
        List<Map<String, Object>> deliverables = request.deliverables() == null || request.deliverables().isEmpty()
                ? deliverables(campaign) : request.deliverables().stream().map(UgcBriefService::toMap).toList();
        brief.write(request.text().trim(), request.tone() != null ? request.tone() : campaign.getTone(), request.guidelines(),
                deliverables, UgcBriefSource.MANUAL, null);
        return mapper.toView(briefs.saveAndFlush(brief));
    }

    private void requireEditable(UgcCampaign campaign) {
        if (campaign.getStatus() != CampaignStatus.SETUP && campaign.getStatus() != CampaignStatus.MATCHING) {
            throw new ConflictException("BRIEF_LOCKED", "The brief can no longer change (campaign is " + campaign.getStatus() + ")");
        }
        if (campaignCreators.findByCampaignIdOrderByCreatedAtAsc(campaign.getId()).stream().anyMatch(CampaignCreator::isOfferSent)) {
            throw new ConflictException("BRIEF_LOCKED", "Offers were already sent: the brief can no longer change");
        }
    }

    // ------------------------------------------------------------------ modèle de texte

    private static String text(UgcCampaign c) {
        StringBuilder sb = new StringBuilder();
        sb.append("Campagne « ").append(c.getName()).append(" » — objectif : ").append(objective(c)).append(".\n\n");
        sb.append("Produit : ").append(c.getProductType());
        if (c.getProductDescription() != null && !c.getProductDescription().isBlank()) {
            sb.append(" — ").append(c.getProductDescription().trim());
        }
        sb.append(".\n\n");
        sb.append("Vous créez un contenu vidéo authentique, tourné comme un témoignage naturel, qui donne envie d'essayer le produit.");
        if (c.getTone() != null) {
            sb.append(" Ton souhaité : ").append(c.getTone()).append('.');
        }
        if (!c.getPlatforms().isEmpty()) {
            sb.append("\nPlateformes : ").append(String.join(", ", c.getPlatforms())).append('.');
        }
        if (!c.getTargetCountries().isEmpty()) {
            sb.append("\nAudience visée : ").append(String.join(", ", c.getTargetCountries())).append('.');
        }
        if (c.getStartDate() != null || c.getEndDate() != null) {
            sb.append("\nCalendrier : ").append(c.getStartDate() == null ? "…" : c.getStartDate())
                    .append(" → ").append(c.getEndDate() == null ? "…" : c.getEndDate()).append('.');
        }
        return sb.toString();
    }

    private static String objective(UgcCampaign c) {
        return switch (c.getObjective()) {
            case AWARENESS -> "notoriété";
            case UGC_CREATION -> "création de contenus UGC";
            case CONVERSIONS -> "conversions";
            case EVENT -> "événement";
            case PRODUCT_SEEDING -> "envoi de produits (seeding)";
        };
    }

    private static String guidelines(UgcCampaign c) {
        List<String> lines = new ArrayList<>(List.of(
                "Filmez en vertical (9:16), lumière naturelle, son clair.",
                "Montrez le produit dans les 3 premières secondes.",
                "Livrez d'abord un DRAFT pour validation, puis le FINAL ; joignez les RAW si demandé.",
                "Mentionnez la collaboration (#ad / #collab) conformément à la réglementation.",
                "Aucun contenu de marque concurrente."));
        if (c.isShipsProduct()) {
            lines.add("Confirmez la réception du produit dans l'application : le délai de livraison court à partir de ce moment.");
        }
        return String.join("\n", lines);
    }

    private static List<Map<String, Object>> deliverables(UgcCampaign c) {
        List<String> formats = c.getFormats().isEmpty() ? List.of("video") : c.getFormats();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String format : formats) {
            out.add(toMap(new BriefDeliverable(format, 1, 30, c.getPlatforms().isEmpty() ? null
                    : com.yougc.enums.SocialPlatform.valueOf(c.getPlatforms().get(0)))));
        }
        return out;
    }

    private static Map<String, Object> toMap(BriefDeliverable d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", d.format());
        m.put("count", d.count());
        if (d.durationSeconds() != null) {
            m.put("durationSeconds", d.durationSeconds());
        }
        if (d.platform() != null) {
            m.put("platform", d.platform().name());
        }
        return m;
    }
}
