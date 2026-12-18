package com.yougc.mapper;

import com.yougc.entity.Brand;
import com.yougc.entity.Creator;
import com.yougc.entity.CreatorAvailability;
import com.yougc.entity.CreatorPortfolioItem;
import com.yougc.dto.Views.AdminCreatorView;
import com.yougc.dto.Views.AvailabilityView;
import com.yougc.dto.Views.BrandView;
import com.yougc.dto.Views.CreatorSummaryView;
import com.yougc.dto.Views.CreatorView;
import com.yougc.dto.Views.PortfolioItemView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.Instant;
import java.util.List;

/** Entités -> vues (MapStruct). */
@Mapper
public interface ProfileMapper {

    BrandView toView(Brand brand);

    @Mapping(target = "coverUrl", ignore = true)
    @Mapping(target = "withCover", ignore = true) // méthode de la vue (copie avec couverture), pas une propriété
    CreatorSummaryView toSummary(Creator creator);

    PortfolioItemView toView(CreatorPortfolioItem item);

    AvailabilityView toView(CreatorAvailability availability);

    List<PortfolioItemView> toPortfolioViews(List<CreatorPortfolioItem> items);

    List<AvailabilityView> toAvailabilityViews(List<CreatorAvailability> items);

    CreatorView toView(Creator creator, List<PortfolioItemView> portfolio, List<AvailabilityView> availability);

    @Mapping(target = "createdAt", source = "createdAt")
    AdminCreatorView toAdminView(Creator creator);

    default Instant map(Instant value) {
        return value;
    }
}
