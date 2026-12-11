package com.yougc.service;

import com.yougc.dto.MarketplaceDtos.MarketplaceCreatorView;
import com.yougc.entity.Brand;
import com.yougc.entity.Creator;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.CreatorRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Lectures groupées (noms de marques, fiches de créateurs) pour les vues de la place de marché : pas de N+1. */
@Component
public class MarketplaceViews {

    private final CreatorRepository creators;
    private final BrandRepository brands;

    public MarketplaceViews(CreatorRepository creators, BrandRepository brands) {
        this.creators = creators;
        this.brands = brands;
    }

    public Map<UUID, MarketplaceCreatorView> creatorSummaries(Collection<UUID> ids) {
        Map<UUID, MarketplaceCreatorView> out = new HashMap<>();
        for (Creator c : creators.findAllById(ids)) {
            out.put(c.getId(), summary(c));
        }
        return out;
    }

    public MarketplaceCreatorView summary(Creator c) {
        return new MarketplaceCreatorView(c.getId(), c.getDisplayName(), c.getUsername(), c.getPrimaryRole(), c.getLocation(),
                c.getTier(), c.getRatingAvg(), c.getRatingCount());
    }

    public Map<UUID, String> brandNames(Collection<UUID> ids) {
        Map<UUID, String> out = new HashMap<>();
        for (Brand b : brands.findAllById(ids)) {
            out.put(b.getId(), b.getCompanyName());
        }
        return out;
    }
}
