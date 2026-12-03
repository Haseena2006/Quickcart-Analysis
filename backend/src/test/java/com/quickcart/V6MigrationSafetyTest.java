package com.quickcart;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V6MigrationSafetyTest {
    private String migration() throws IOException {
        return Files.readString(Path.of("src/main/resources/db/migration/V6__separate_demo_customer_profiles.sql"));
    }

    @Test
    void migrationHasNoDanglingAndStatement() throws IOException {
        String sql = migration();

        assertFalse(Pattern.compile(";\\s*AND\\b", Pattern.CASE_INSENSITIVE).matcher(sql).find());
        assertTrue(sql.stripTrailing().endsWith(";"));
    }

    @Test
    void existingProfilesAreClassifiedOnlyFromTheirOrderAssociations() throws IOException {
        String sql = migration();
        int start = sql.indexOf("UPDATE customers c");
        int end = sql.indexOf("INSERT INTO customers", start);
        String classification = sql.substring(start, end);

        assertTrue(classification.contains("o.customer_id = c.id"));
        assertTrue(classification.contains("o.demo_data = TRUE"));
        assertTrue(classification.contains("o.demo_data = FALSE"));
        assertFalse(classification.contains("customer_name"));
    }

    @Test
    void migrationReassignsOnlyDemoOrderAssociations() throws IOException {
        String sql = migration();
        int start = sql.lastIndexOf("UPDATE orders o");
        String reassignment = sql.substring(start);

        assertTrue(reassignment.contains("SET customer_id = demo_customers.id"));
        assertTrue(reassignment.contains("o.demo_data = TRUE"));
        assertFalse(reassignment.contains("o.demo_data = FALSE"));
        assertTrue(reassignment.contains("DISTINCT ON (c.owner_id, LOWER(BTRIM(c.name)))"));
        assertTrue(reassignment.contains("ORDER BY c.owner_id, LOWER(BTRIM(c.name)), c.id"));
    }

    @Test
    void migrationDoesNotDeleteOrRecreateExistingTablesOrRows() throws IOException {
        String sql = migration().toUpperCase();

        assertFalse(sql.contains("DELETE FROM"));
        assertFalse(sql.contains("TRUNCATE"));
        assertFalse(sql.contains("DROP TABLE"));
        assertFalse(sql.contains("CREATE TABLE"));
    }
}
