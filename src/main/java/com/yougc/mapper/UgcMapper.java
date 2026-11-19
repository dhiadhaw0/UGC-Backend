package com.yougc.mapper;

import com.yougc.dto.UgcDtos.BriefView;
import com.yougc.dto.UgcDtos.CampaignHistoryView;
import com.yougc.dto.UgcDtos.CampaignSummaryView;
import com.yougc.dto.UgcDtos.CampaignView;
import com.yougc.entity.UgcBrief;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCampaignStatusHistory;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** Campagnes UGC : entités -> vues (les vues qui demandent du contexte sont construites par les services). */
@Mapper
public interface UgcMapper {

    CampaignView toView(UgcCampaign campaign);

    CampaignSummaryView toSummary(UgcCampaign campaign);

    @Mapping(target = "text", source = "generatedText")
    @Mapping(target = "campaignId", source = "campaignId")
    BriefView toView(UgcBrief brief);

    @Mapping(target = "from", source = "fromStatus")
    @Mapping(target = "to", source = "toStatus")
    CampaignHistoryView toView(UgcCampaignStatusHistory history);
}
