package com.yougc.service;

import com.yougc.dto.PageResponse;
import com.yougc.dto.Views.CreatorSummaryView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Photo de couverture d'un créateur dans les listes (recherche, favoris, recommandations) : la <b>première image du
 * portfolio dont l'analyse antivirus est {@code CLEAN}</b>, dans l'ordre choisi par le créateur. Une vidéo n'est jamais
 * une couverture (aucune vignette n'est générée) ; sans image saine, le champ est absent et l'application garde sa photo
 * de métier. Une seule requête pour toute la page.
 */
@Component
public class CreatorCovers {

    private final JdbcClient jdbc;

    public CreatorCovers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<UUID, String> of(Set<UUID> creatorIds) {
        if (creatorIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> covers = new HashMap<>();
        jdbc.sql("""
                        SELECT DISTINCT ON (i.creator_id) i.creator_id, i.media_url
                        FROM creator_portfolio_items i
                        JOIN files f ON f.storage_key = i.storage_key AND f.deleted_at IS NULL
                        WHERE i.creator_id IN (:ids) AND i.deleted_at IS NULL AND i.media_type = 'IMAGE' AND f.scan_status = 'CLEAN'
                        ORDER BY i.creator_id, i.position, i.created_at, i.id""")
                .param("ids", creatorIds)
                .query((rs, n) -> Map.entry(rs.getObject("creator_id", UUID.class), rs.getString("media_url")))
                .list().forEach(e -> covers.put(e.getKey(), e.getValue()));
        return covers;
    }

    public List<CreatorSummaryView> attach(List<CreatorSummaryView> summaries) {
        Map<UUID, String> covers = of(summaries.stream().map(CreatorSummaryView::id).collect(Collectors.toSet()));
        return summaries.stream().map(s -> s.withCover(covers.get(s.id()))).toList();
    }

    public PageResponse<CreatorSummaryView> attach(PageResponse<CreatorSummaryView> page) {
        return new PageResponse<>(attach(page.content()), page.page(), page.size(), page.totalElements(), page.totalPages());
    }
}
