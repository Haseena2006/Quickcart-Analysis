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
        return Files.readString(Path.of("src/main/resources/db/migration/V6__separate_demo_customer_profiles.sql"))
                .replace("\r\n", "\n");
    }

    @Test
    void migrationHasNoDanglingAndStatement() throws IOException {
        String sql = migration();

        assertFalse(Pattern.compile(";\\s*AND\\b", Pattern.CASE_INSENSITIVE).matcher(sql).find());
        assertTrue(sql.stripTrailing().endsWith(";"));
    }

    @Test
    void existingProfilesWithUnknownProvenanceRemainReal() throws IOException {
        String sql = migration();
        int reset = sql.indexOf("UPDATE customers\nSET demo_data = FALSE;");
        int insert = sql.indexOf("INSERT INTO customers", reset);

        assertTrue(reset >= 0);
        assertTrue(insert > reset);
        assertFalse(sql.contains("UPDATE customers c"));
        assertTrue(sql.substring(insert).contains("o.demo_data = TRUE"));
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
