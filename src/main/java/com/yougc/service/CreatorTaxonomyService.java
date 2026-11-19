package com.yougc.service;

import com.yougc.dto.UgcDtos.NamedRef;
import com.yougc.dto.UgcDtos.TagView;
import com.yougc.dto.UgcDtos.TaxonomyView;
import com.yougc.enums.TagType;
import com.yougc.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Catégories et étiquettes (style, ton, format, personnalité) des créateurs : données de référence et rattachements. */
@Service
public class CreatorTaxonomyService {

    private final JdbcClient jdbc;

    public CreatorTaxonomyService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public TaxonomyView taxonomy() {
        List<NamedRef> categories = jdbc.sql("SELECT id, name FROM creator_categories WHERE deleted_at IS NULL ORDER BY name")
                .query((rs, i) -> new NamedRef(rs.getObject("id", UUID.class), rs.getString("name"))).list();
        List<TagView> tags = jdbc.sql("SELECT id, type, value FROM creator_tags WHERE deleted_at IS NULL ORDER BY type, value")
                .query((rs, i) -> new TagView(rs.getObject("id", UUID.class), TagType.valueOf(rs.getString("type")), rs.getString("value"))).list();
        return new TaxonomyView(categories, tags);
    }

    @Transactional(readOnly = true)
    public List<NamedRef> categoriesOf(UUID creatorId) {
        return jdbc.sql("SELECT c.id, c.name FROM creator_category_mapping m JOIN creator_categories c ON c.id = m.category_id "
                        + "WHERE m.creator_id = :creator ORDER BY c.name")
                .param("creator", creatorId)
                .query((rs, i) -> new NamedRef(rs.getObject("id", UUID.class), rs.getString("name"))).list();
    }

    @Transactional(readOnly = true)
    public List<TagView> tagsOf(UUID creatorId) {
        return jdbc.sql("SELECT t.id, t.type, t.value FROM creator_tag_mapping m JOIN creator_tags t ON t.id = m.tag_id "
                        + "WHERE m.creator_id = :creator ORDER BY t.type, t.value")
                .param("creator", creatorId)
                .query((rs, i) -> new TagView(rs.getObject("id", UUID.class), TagType.valueOf(rs.getString("type")), rs.getString("value"))).list();
    }

    /** Remplace les catégories du créateur ; un identifiant inconnu est refusé (400). */
    @Transactional
    public void replaceCategories(UUID creatorId, Collection<UUID> categoryIds) {
        Set<UUID> ids = new HashSet<>(categoryIds);
        if (!ids.isEmpty()) {
            Long found = jdbc.sql("SELECT count(*) FROM creator_categories WHERE deleted_at IS NULL AND id IN (:ids)")
                    .param("ids", ids).query(Long.class).single();
            if (found == null || found != ids.size()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATEGORY", "One of the categories does not exist");
            }
        }
        jdbc.sql("DELETE FROM creator_category_mapping WHERE creator_id = :creator").param("creator", creatorId).update();
        for (UUID id : ids) {
            jdbc.sql("INSERT INTO creator_category_mapping (creator_id, category_id) VALUES (:creator, :category)")
                    .param("creator", creatorId).param("category", id).update();
        }
    }

    @Transactional
    public void replaceTags(UUID creatorId, Collection<UUID> tagIds) {
        Set<UUID> ids = new HashSet<>(tagIds);
        if (!ids.isEmpty()) {
            Long found = jdbc.sql("SELECT count(*) FROM creator_tags WHERE deleted_at IS NULL AND id IN (:ids)")
                    .param("ids", ids).query(Long.class).single();
            if (found == null || found != ids.size()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TAG", "One of the tags does not exist");
            }
        }
        jdbc.sql("DELETE FROM creator_tag_mapping WHERE creator_id = :creator").param("creator", creatorId).update();
        for (UUID id : ids) {
            jdbc.sql("INSERT INTO creator_tag_mapping (creator_id, tag_id) VALUES (:creator, :tag)")
                    .param("creator", creatorId).param("tag", id).update();
        }
    }

    /** Noms de catégories (en minuscules) de plusieurs créateurs, en une requête. */
    @Transactional(readOnly = true)
    public Map<UUID, Set<String>> categoryNamesOf(Collection<UUID> creatorIds) {
        return grouped(creatorIds, "SELECT m.creator_id, lower(c.name) AS v FROM creator_category_mapping m "
                + "JOIN creator_categories c ON c.id = m.category_id WHERE m.creator_id IN (:ids)");
    }

    /** Étiquettes de ton (en minuscules) de plusieurs créateurs, en une requête. */
    @Transactional(readOnly = true)
    public Map<UUID, Set<String>> toneTagsOf(Collection<UUID> creatorIds) {
        return grouped(creatorIds, "SELECT m.creator_id, lower(t.value) AS v FROM creator_tag_mapping m "
                + "JOIN creator_tags t ON t.id = m.tag_id WHERE t.type = 'TONE' AND m.creator_id IN (:ids)");
    }

    private Map<UUID, Set<String>> grouped(Collection<UUID> creatorIds, String sql) {
        Map<UUID, Set<String>> out = new HashMap<>();
        if (creatorIds.isEmpty()) {
            return out;
        }
        jdbc.sql(sql).param("ids", creatorIds).query((rs, i) -> {
            out.computeIfAbsent(rs.getObject("creator_id", UUID.class), k -> new HashSet<>()).add(rs.getString("v"));
            return null;
        }).list();
        return out;
    }
}
