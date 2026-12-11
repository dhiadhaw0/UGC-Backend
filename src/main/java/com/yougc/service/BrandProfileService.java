package com.yougc.service;

import com.yougc.mapper.ProfileMapper;

import com.yougc.exception.ResourceNotFoundException;
import com.yougc.entity.Brand;
import com.yougc.repository.BrandRepository;
import com.yougc.dto.Commands.BrandUpdate;
import com.yougc.dto.Views.BrandView;
import com.yougc.util.Currencies;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Profil marque : une marque ne lit et ne modifie que SON profil (retrouvé via l'utilisateur connecté). */
@Service
public class BrandProfileService {

    private final BrandRepository brands;
    private final ProfileMapper mapper;

    public BrandProfileService(BrandRepository brands, ProfileMapper mapper) {
        this.brands = brands;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public BrandView getByUserId(UUID userId) {
        return mapper.toView(find(userId));
    }

    /** Id du profil marque de l'utilisateur connecté (pour que les autres services filtrent par propriétaire). */
    @Transactional(readOnly = true)
    public UUID brandIdOf(UUID userId) {
        return find(userId).getId();
    }

    /** Nom de la marque (affiché aux autres participants d'un projet). */
    @Transactional(readOnly = true)
    public String nameOfBrand(UUID brandId) {
        return brands.findById(brandId).map(com.yougc.entity.Brand::getCompanyName)
                .orElseThrow(() -> new ResourceNotFoundException("brand", brandId));
    }

    /** Utilisateur propriétaire d'un profil marque (pour les notifications et le chat). */
    @Transactional(readOnly = true)
    public UUID userIdOfBrand(UUID brandId) {
        return brands.findById(brandId).map(com.yougc.entity.Brand::getUserId)
                .orElseThrow(() -> new ResourceNotFoundException("brand", brandId));
    }

    @Transactional
    public BrandView update(UUID userId, BrandUpdate cmd) {
        Brand brand = find(userId);
        String currency = Currencies.requestedOrPlatform(cmd.currency());
        brand.update(cmd.companyName().trim(), cmd.industry(), cmd.website(), cmd.description(), cmd.logoUrl(),
                cmd.location(), cmd.targetGeo(), cmd.targetAge(), cmd.targetGender(),
                Currencies.checkedAmount(cmd.defaultBudget(), currency), currency);
        return mapper.toView(brand);
    }

    private Brand find(UUID userId) {
        return brands.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("brand profile", userId));
    }
}
