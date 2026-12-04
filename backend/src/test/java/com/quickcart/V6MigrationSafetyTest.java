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
    void existingProfilesBecomeUnknownAndNewProfilesDefaultToReal() throws IOException {
        String sql = migration();
        int classification = sql.indexOf("UPDATE customers\nSET customer_provenance = 'UNKNOWN';");

        assertTrue(classification >= 0);
        assertTrue(sql.contains("ALTER COLUMN customer_provenance SET DEFAULT 'REAL'"));
        assertTrue(sql.contains("CHECK (customer_provenance IN ('REAL', 'DEMO', 'UNKNOWN'))"));
        assertTrue(sql.contains("INSERT INTO customers (name, owner_id, customer_provenance)"));
        assertTrue(sql.contains("o.demo_data IS TRUE"));
    }

    @Test
    void normalizedNameConflictsArePreflightedBeforeSchemaChanges() throws IOException {
        String sql = migration();
        int preflight = sql.indexOf("GROUP BY owner_id, LOWER(BTRIM(name))");
        int firstSchemaChange = sql.indexOf("ALTER TABLE customers");

        assertTrue(preflight >= 0);
        assertTrue(firstSchemaChange > preflight);
        assertTrue(sql.contains("V6 preflight stopped: customer profiles collide after LOWER(BTRIM(name))"));
        assertTrue(sql.contains("resolve duplicates manually without deleting or renaming records"));
    }

    @Test
    void demoProfileConflictsFailAndRelinkIsVerified() throws IOException {
        String sql = migration();

        assertFalse(sql.contains("ON CONFLICT DO NOTHING"));
        assertTrue(sql.contains("WHEN unique_violation"));
        assertTrue(sql.contains("verify customer ID sequence and profile indexes"));
        assertTrue(sql.contains("c.id = o.customer_id"));
        assertTrue(sql.contains("c.customer_provenance = 'DEMO'"));
        assertTrue(sql.contains("o.owner_id = c.owner_id"));
        assertTrue(sql.contains("a demo order is not linked to its matching same-owner DEMO customer profile"));
    }

    @Test
    void migrationReassignsOnlyDemoOrderAssociations() throws IOException {
        String sql = migration();
        int start = sql.lastIndexOf("UPDATE orders o");
        String reassignment = sql.substring(start);

        assertTrue(reassignment.contains("SET customer_id = c.id"));
        assertTrue(reassignment.contains("c.customer_provenance = 'DEMO'"));
        assertTrue(reassignment.contains("o.demo_data IS TRUE"));
        assertFalse(reassignment.contains("o.demo_data = FALSE"));
        assertTrue(reassignment.contains("o.owner_id = c.owner_id"));
        assertTrue(reassignment.contains("LOWER(BTRIM(o.customer_name)) = LOWER(BTRIM(c.name))"));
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
