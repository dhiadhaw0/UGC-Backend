package com.yougc.mapper;

import com.yougc.dto.CatalogViews.CampaignSizeView;
import com.yougc.dto.CatalogViews.DefaultRoleView;
import com.yougc.dto.CatalogViews.ProductionTypeView;
import com.yougc.dto.CatalogViews.RateRangeView;
import com.yougc.dto.CatalogViews.SizeRoleView;
import com.yougc.entity.CampaignSizeSpec;
import com.yougc.entity.DefaultRole;
import com.yougc.entity.ProductionType;
import com.yougc.entity.RateRange;
import com.yougc.entity.SizeRole;
import com.yougc.enums.BookingMode;
import org.mapstruct.Mapper;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Référentiel : entités -> vues, avec un ordre de sortie déterministe pour les collections. */
@Mapper
public interface CatalogMapper {

    ProductionTypeView toView(ProductionType type);

    CampaignSizeView toView(CampaignSizeSpec size);

    RateRangeView toView(RateRange range);

    DefaultRoleView toView(DefaultRole role);

    SizeRoleView toView(SizeRole role);

    default List<BookingMode> bookingModes(Set<BookingMode> modes) {
        return modes.stream().sorted().toList();
    }

    default List<DefaultRoleView> defaultRoles(Set<DefaultRole> roles) {
        return roles.stream().sorted(Comparator.comparing(DefaultRole::role)).map(this::toView).toList();
    }

    default List<SizeRoleView> sizeRoles(Set<SizeRole> roles) {
        return roles.stream().sorted(Comparator.comparing(SizeRole::role)).map(this::toView).toList();
    }
}
