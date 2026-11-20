package com.yougc;

import com.yougc.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Performance (spec section 11) : « index sur toutes les clés étrangères ». Une clé étrangère sans index rend les
 * jointures et les suppressions de la table référencée lentes (parcours complet de la table qui référence).
 */
class IndexAuditIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyForeignKeyColumnIsTheLeadingColumnOfAnIndex() {
        List<String> missing = jdbc.queryForList("""
                SELECT c.conrelid::regclass::text || '.' || a.attname AS fk
                  FROM pg_constraint c
                  JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
                 WHERE c.contype = 'f'
                   AND c.connamespace = 'public'::regnamespace
                   AND NOT EXISTS (SELECT 1 FROM pg_index i
                                    WHERE i.indrelid = c.conrelid AND i.indisvalid AND i.indkey[0] = c.conkey[1])
                 ORDER BY 1
                """, String.class);
        assertThat(missing).as("clés étrangères sans index (à ajouter dans une migration)").isEmpty();
    }
}
