package com.yougc.service;

import com.yougc.dto.AdminCatalogDtos.CampaignSizeRequest;
import com.yougc.dto.AdminCatalogDtos.DefaultRoleRequest;
import com.yougc.dto.AdminCatalogDtos.ProductionTypeRequest;
import com.yougc.dto.AdminCatalogDtos.SettingEntry;
import com.yougc.dto.AdminCatalogDtos.SizeRoleRequest;
import com.yougc.dto.CatalogViews.CampaignSizeView;
import com.yougc.dto.CatalogViews.DefaultRoleView;
import com.yougc.dto.CatalogViews.ProductionTypeView;
import com.yougc.dto.CatalogViews.SizeRoleView;
import com.yougc.enums.BookingMode;
import com.yougc.enums.CampaignSize;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.ProductionComplexity;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.util.Currencies;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Catalogue en écriture (back-office) : types de production (modes de réservation, rôles par défaut, activation) et
 * tailles de campagne. Chaque changement est audité (avant / après).
 *
 * <p><b>Limites assumées</b> : les <i>métiers</i> ({@code CreativeRole}), les <i>catégories</i>, les paliers et les tailles
 * (S, M, L) sont des énumérations protégées par des contraintes de base : en ajouter demande une version du code et une
 * migration, pas un écran. Un type de production se <b>désactive</b> (il disparaît du catalogue, ses briefs restent) ;
 * il ne se supprime pas.
 */
@Service
public class AdminCatalogService {

    private static final int MAX_TYPES_NAME = 100;

    private final JdbcClient jdbc;
    private final AuditService audit;

    public AdminCatalogService(JdbcClient jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ paramètres (lecture)

    @Transactional(readOnly = true)
    public List<SettingEntry> settings() {
        return jdbc.sql("SELECT key, value, description, updated_at FROM platform_settings ORDER BY key")
                .query((rs, n) -> {
                    Timestamp at = rs.getTimestamp("updated_at");
                    return new SettingEntry(rs.getString("key"), rs.getString("value"), rs.getString("description"),
                            at == null ? null : at.toInstant());
                }).list();
    }

    // ------------------------------------------------------------------ types de production

    /** Tous les types, actifs ou non (le catalogue public ne liste que les actifs). */
    @Transactional(readOnly = true)
    public List<ProductionTypeView> productionTypes() {
        return readTypes(null);
    }

    @Transactional
    public ProductionTypeView createProductionType(UUID adminId, ProductionTypeRequest request) {
        validateType(request, null);
        boolean campaign = request.category() == ProductionCategory.CAMPAIGN_PRODUCTION;
        UUID id = jdbc.sql("INSERT INTO production_types (name, category, complexity, description, is_campaign, is_active)"
                        + " VALUES (:name, :category, :complexity, :description, :campaign, :active) RETURNING id")
                .param("name", request.name().trim()).param("category", request.category().name())
                .param("complexity", request.complexity().name()).param("description", blank(request.description()))
                .param("campaign", campaign).param("active", request.active())
                .query(UUID.class).single();
        writeModesAndRoles(id, request);
        audit.record(adminId, "PRODUCTION_TYPE_CREATED", "ProductionType", id, null, summary(request));
        return readTypes(id).get(0);
    }

    @Transactional
    public ProductionTypeView updateProductionType(UUID adminId, UUID id, ProductionTypeRequest request) {
        ProductionTypeView before = readTypes(id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("production type", id));
        boolean wasCampaign = before.campaign();
        boolean isCampaign = request.category() == ProductionCategory.CAMPAIGN_PRODUCTION;
        if (wasCampaign != isCampaign) {
            throw new BusinessRuleException("PRODUCTION_TYPE_CAMPAIGN_FIXED",
                    "A production type cannot become, or stop being, a campaign type");
        }
        validateType(request, id);
        jdbc.sql("UPDATE production_types SET name = :name, category = :category, complexity = :complexity,"
                        + " description = :description, is_active = :active, updated_at = now() WHERE id = :id")
                .param("name", request.name().trim()).param("category", request.category().name())
                .param("complexity", request.complexity().name()).param("description", blank(request.description()))
                .param("active", request.active()).param("id", id).update();
        jdbc.sql("DELETE FROM production_type_booking_modes WHERE production_type_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM production_type_default_roles WHERE production_type_id = :id").param("id", id).update();
        writeModesAndRoles(id, request);
        audit.record(adminId, "PRODUCTION_TYPE_UPDATED", "ProductionType", id, summary(before), summary(request));
        return readTypes(id).get(0);
    }

    private void validateType(ProductionTypeRequest request, UUID selfId) {
        String name = request.name().trim();
        if (name.isEmpty() || name.length() > MAX_TYPES_NAME) {
            throw new BusinessRuleException("VALIDATION_FAILED", "name must be 1 to 100 characters");
        }
        // le nom est unique sans tenir compte de la casse, y compris parmi les types retirés (index unique en base)
        boolean taken = jdbc.sql("SELECT count(*) FROM production_types WHERE lower(name) = lower(:name) AND id <> :self")
                .param("name", name).param("self", selfId == null ? new UUID(0, 0) : selfId)
                .query(Long.class).single() > 0;
        if (taken) {
            throw new ConflictException("PRODUCTION_TYPE_NAME_TAKEN", "A production type already has this name");
        }
        Set<BookingMode> modes = new HashSet<>(request.bookingModes());
        if (request.category() == ProductionCategory.CAMPAIGN_PRODUCTION && modes.contains(BookingMode.BUILD)) {
            throw new BusinessRuleException("PRODUCTION_TYPE_CAMPAIGN_MODE",
                    "A campaign production is booked by proposals (SUGGEST or CURATED), never BUILD");
        }
        Set<CreativeRole> seen = new HashSet<>();
        for (DefaultRoleRequest r : request.defaultRoles()) {
            if (!seen.add(r.role())) {
                throw new BusinessRuleException("DUPLICATE_ROLE", "A role appears twice: " + r.role());
            }
        }
        if (request.defaultRoles().stream().noneMatch(DefaultRoleRequest::required)) {
            throw new BusinessRuleException("PRODUCTION_TYPE_NEEDS_REQUIRED_ROLE", "At least one default role must be required");
        }
    }

    private void writeModesAndRoles(UUID id, ProductionTypeRequest request) {
        for (BookingMode mode : new HashSet<>(request.bookingModes())) {
            jdbc.sql("INSERT INTO production_type_booking_modes (production_type_id, booking_mode) VALUES (:id, :mode)")
                    .param("id", id).param("mode", mode.name()).update();
        }
        for (DefaultRoleRequest r : request.defaultRoles()) {
            jdbc.sql("INSERT INTO production_type_default_roles (production_type_id, role, is_required, quantity)"
                            + " VALUES (:id, :role, :required, :quantity)")
                    .param("id", id).param("role", r.role().name()).param("required", r.required())
                    .param("quantity", r.quantity()).update();
        }
    }

    private List<ProductionTypeView> readTypes(UUID onlyId) {
        String filter = " WHERE deleted_at IS NULL" + (onlyId == null ? "" : " AND id = :id");
        var query = jdbc.sql("SELECT id, name, category, complexity, description, is_campaign, is_active FROM production_types"
                + filter + " ORDER BY category, name");
        if (onlyId != null) {
            query = query.param("id", onlyId);
        }
        record Row(UUID id, String name, ProductionCategory category, ProductionComplexity complexity, String description,
                   boolean campaign, boolean active) {
        }
        List<Row> rows = query.query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("name"),
                ProductionCategory.valueOf(rs.getString("category")), ProductionComplexity.valueOf(rs.getString("complexity")),
                rs.getString("description"), rs.getBoolean("is_campaign"), rs.getBoolean("is_active"))).list();
        Map<UUID, List<BookingMode>> modes = new LinkedHashMap<>();
        jdbc.sql("SELECT production_type_id, booking_mode FROM production_type_booking_modes ORDER BY booking_mode")
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), BookingMode.valueOf(rs.getString(2)))).list()
                .forEach(e -> modes.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        Map<UUID, List<DefaultRoleView>> roles = new LinkedHashMap<>();
        jdbc.sql("SELECT production_type_id, role, is_required, quantity FROM production_type_default_roles ORDER BY role")
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class),
                        new DefaultRoleView(CreativeRole.valueOf(rs.getString(2)), rs.getBoolean(3), rs.getInt(4)))).list()
                .forEach(e -> roles.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return rows.stream().map(r -> new ProductionTypeView(r.id(), r.name(), r.category(), r.complexity(), r.description(),
                r.campaign(), r.active(), modes.getOrDefault(r.id(), List.of()), roles.getOrDefault(r.id(), List.of())))
                .collect(Collectors.toList());
    }

    // ------------------------------------------------------------------ tailles de campagne

    @Transactional(readOnly = true)
    public List<CampaignSizeView> campaignSizes() {
        return readSizes(null);
    }

    @Transactional
    public CampaignSizeView updateCampaignSize(UUID adminId, UUID id, CampaignSizeRequest request) {
        CampaignSizeView before = readSizes(id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("campaign size", id));
        String currency = Currencies.requestedOrPlatform(request.currency() == null ? before.currency() : request.currency());
        BigDecimal min = Currencies.checkedAmount(request.minBudget(), currency);
        BigDecimal max = Currencies.checkedAmount(request.maxBudget(), currency);
        if (min.compareTo(max) > 0) {
            throw new BusinessRuleException("CAMPAIGN_SIZE_RANGE_INVALID", "minBudget must not exceed maxBudget");
        }
        if (request.minPhotos() > request.maxPhotos() || request.minVideos() > request.maxVideos()) {
            throw new BusinessRuleException("CAMPAIGN_SIZE_RANGE_INVALID", "A minimum must not exceed its maximum");
        }
        Set<CreativeRole> seen = new HashSet<>();
        for (SizeRoleRequest r : request.roles()) {
            if (!seen.add(r.role())) {
                throw new BusinessRuleException("DUPLICATE_ROLE", "A role appears twice: " + r.role());
            }
        }
        // les plages de budget de deux tailles ne se chevauchent pas (elles peuvent se toucher)
        for (CampaignSizeView other : readSizes(null)) {
            if (!other.id().equals(id) && min.compareTo(other.maxBudget()) < 0 && other.minBudget().compareTo(max) < 0
                    && other.currency().equalsIgnoreCase(currency)) {
                throw new BusinessRuleException("CAMPAIGN_SIZE_OVERLAP",
                        "The budget range overlaps size " + other.size());
            }
        }
        jdbc.sql("UPDATE campaign_sizes SET min_budget = :min, max_budget = :max, min_photos = :minPhotos,"
                        + " max_photos = :maxPhotos, min_videos = :minVideos, max_videos = :maxVideos,"
                        + " description = :description, currency = :currency, updated_at = now() WHERE id = :id")
                .param("min", min).param("max", max).param("minPhotos", request.minPhotos())
                .param("maxPhotos", request.maxPhotos()).param("minVideos", request.minVideos())
                .param("maxVideos", request.maxVideos()).param("description", blank(request.description()))
                .param("currency", currency).param("id", id).update();
        jdbc.sql("DELETE FROM campaign_size_roles WHERE campaign_size_id = :id").param("id", id).update();
        for (SizeRoleRequest r : request.roles()) {
            jdbc.sql("INSERT INTO campaign_size_roles (campaign_size_id, role, quantity) VALUES (:id, :role, :quantity)")
                    .param("id", id).param("role", r.role().name()).param("quantity", r.quantity()).update();
        }
        CampaignSizeView after = readSizes(id).get(0);
        audit.record(adminId, "CAMPAIGN_SIZE_UPDATED", "CampaignSize", id, summary(before), summary(after));
        return after;
    }

    private List<CampaignSizeView> readSizes(UUID onlyId) {
        var query = jdbc.sql("SELECT id, size, min_budget, max_budget, min_photos, max_photos, min_videos, max_videos,"
                + " description, currency FROM campaign_sizes" + (onlyId == null ? "" : " WHERE id = :id")
                + " ORDER BY min_budget");
        if (onlyId != null) {
            query = query.param("id", onlyId);
        }
        Map<UUID, List<SizeRoleView>> roles = new LinkedHashMap<>();
        jdbc.sql("SELECT campaign_size_id, role, quantity FROM campaign_size_roles ORDER BY role")
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class),
                        new SizeRoleView(CreativeRole.valueOf(rs.getString(2)), rs.getInt(3)))).list()
                .forEach(e -> roles.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return query.query((rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new CampaignSizeView(id, CampaignSize.valueOf(rs.getString("size")), rs.getBigDecimal("min_budget"),
                    rs.getBigDecimal("max_budget"), rs.getInt("min_photos"), rs.getInt("max_photos"),
                    rs.getInt("min_videos"), rs.getInt("max_videos"), rs.getString("description"),
                    rs.getString("currency").trim(), roles.getOrDefault(id, List.of()));
        }).list();
    }

    // ------------------------------------------------------------------ audit

    private static Map<String, Object> summary(ProductionTypeRequest r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", r.name().trim());
        m.put("category", r.category().name());
        m.put("complexity", r.complexity().name());
        m.put("active", r.active());
        m.put("bookingModes", r.bookingModes().stream().map(Enum::name).sorted().toList());
        m.put("defaultRoles", r.defaultRoles().stream().map(x -> x.role() + "x" + x.quantity() + (x.required() ? "!" : "")).sorted().toList());
        return m;
    }

    private static Map<String, Object> summary(ProductionTypeView v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", v.name());
        m.put("category", v.category().name());
        m.put("complexity", v.complexity().name());
        m.put("active", v.active());
        m.put("bookingModes", v.bookingModes().stream().map(Enum::name).sorted().toList());
        m.put("defaultRoles", v.defaultRoles().stream().map(x -> x.role() + "x" + x.quantity() + (x.required() ? "!" : "")).sorted().toList());
        return m;
    }

    private static Map<String, Object> summary(CampaignSizeView v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("size", v.size().name());
        m.put("budget", v.minBudget().toPlainString() + "-" + v.maxBudget().toPlainString() + " " + v.currency());
        m.put("photos", v.minPhotos() + "-" + v.maxPhotos());
        m.put("videos", v.minVideos() + "-" + v.maxVideos());
        m.put("roles", v.roles().stream().map(x -> x.role() + "x" + x.quantity()).sorted().toList());
        return m;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
