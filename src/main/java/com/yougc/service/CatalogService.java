package com.yougc.service;

import com.yougc.dto.CatalogViews.CampaignSizeView;
import com.yougc.dto.CatalogViews.ProductionTypeView;
import com.yougc.dto.CatalogViews.RateRangeView;
import com.yougc.entity.CampaignSizeSpec;
import com.yougc.entity.ProductionType;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CampaignSize;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProductionCategory;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.CatalogMapper;
import com.yougc.repository.CampaignSizeSpecRepository;
import com.yougc.repository.ProductionTypeRepository;
import com.yougc.repository.RateRangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Référentiel de production en lecture seule (données de départ chargées par Flyway). */
@Service
public class CatalogService {

    private final ProductionTypeRepository productionTypes;
    private final CampaignSizeSpecRepository campaignSizes;
    private final RateRangeRepository rateRanges;
    private final CatalogMapper mapper;

    public CatalogService(ProductionTypeRepository productionTypes, CampaignSizeSpecRepository campaignSizes,
                          RateRangeRepository rateRanges, CatalogMapper mapper) {
        this.productionTypes = productionTypes;
        this.campaignSizes = campaignSizes;
        this.rateRanges = rateRanges;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<ProductionTypeView> listProductionTypes(ProductionCategory category) {
        List<ProductionType> types = category == null
                ? productionTypes.findByActiveTrueOrderByCategoryAscNameAsc()
                : productionTypes.findByActiveTrueAndCategoryOrderByNameAsc(category);
        return types.stream().map(mapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public ProductionTypeView getProductionType(UUID id) {
        return mapper.toView(findProductionType(id));
    }

    @Transactional(readOnly = true)
    public List<CampaignSizeView> listCampaignSizes() {
        return campaignSizes.findAllByOrderByMinBudgetAsc().stream().map(mapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public List<RateRangeView> listRateRanges(CreativeRole role, BudgetTier tier) {
        return rateRanges.findAllByOrderByRoleAscMinRateAsc().stream()
                .filter(r -> role == null || r.getRole() == role)
                .filter(r -> tier == null || r.getBudgetTier() == tier)
                .map(mapper::toView)
                .toList();
    }

    /** Pour les autres services : le type (actif ou non) ou 404. */
    @Transactional(readOnly = true)
    public ProductionType findProductionType(UUID id) {
        return productionTypes.findById(id).orElseThrow(() -> new ResourceNotFoundException("production type", id));
    }

    @Transactional(readOnly = true)
    public Optional<ProductionType> findProductionTypeOptional(UUID id) {
        return productionTypes.findById(id);
    }

    /** Entités des tailles de campagne (pour les autres services). */
    @Transactional(readOnly = true)
    public List<CampaignSizeSpec> listCampaignSpecs() {
        return campaignSizes.findAllByOrderByMinBudgetAsc();
    }

    @Transactional(readOnly = true)
    public Optional<CampaignSizeSpec> findCampaignSize(CampaignSize size) {
        return campaignSizes.findBySize(size);
    }
}
