package com.quickcart;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V6MigrationPostgresIntegrationTest {
    private static final String DATABASE_URL_ENV = "QUICKCART_V6_TEST_DATABASE_URL";
    private static final String DATABASE_PASSWORD_ENV = "QUICKCART_V6_TEST_DATABASE_PASSWORD";
    private static final String DISPOSABLE_ENV = "QUICKCART_V6_TEST_DATABASE_DISPOSABLE";
    private String databasePassword;

    @Test
    void v5BackfillAndV6KeepAmbiguousProfilesUnknownAndResetOnlySafeDemoProfiles() throws Exception {
        String databaseUrl = System.getenv(DATABASE_URL_ENV);
        Assumptions.assumeTrue(databaseUrl != null && !databaseUrl.isBlank(),
                "Set " + DATABASE_URL_ENV + " to a disposable local PostgreSQL database to run this integration test");
        assertEquals("true", System.getenv(DISPOSABLE_ENV),
                "The integration test requires explicit confirmation that its database is disposable");
        assertTrue(databaseUrl.matches(
                        "^jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::\\d+)?/quickcart_v6_test(?:\\?.*)?$"),
                "The migration test only accepts the dedicated local quickcart_v6_test database");
        databasePassword = System.getenv(DATABASE_PASSWORD_ENV);
        assertTrue(databasePassword != null && !databasePassword.isBlank(),
                "Set " + DATABASE_PASSWORD_ENV + " to the local quickcart_v6_test PostgreSQL password");

        String schema = "v6_" + UUID.randomUUID().toString().replace("-", "");
        boolean schemaCreated = false;
        try {
            createDisposableSchema(databaseUrl, schema);
            schemaCreated = true;

            flyway(databaseUrl, schema, "2").migrate();
            seedUsersOrdersAndProducts(databaseUrl, schema);
            flyway(databaseUrl, schema, "4").migrate();
            createPreV5Profiles(databaseUrl, schema);

            flyway(databaseUrl, schema, "5").migrate();
            assertEquals(1, scalarLong(databaseUrl, schema, """
                    SELECT count(*)
                    FROM orders
                    WHERE id = 2 AND customer_id = 1 AND demo_data = TRUE
                    """), "V5 must link the same-name demo order to the pre-existing manual profile");

            Map<Long, Long> realOrderAssociations = realOrderAssociations(databaseUrl, schema);
            List<String> existingCustomerFields = existingCustomerFields(databaseUrl, schema);
            String existingProducts = tableContents(databaseUrl, schema, "products");
            String existingCategories = tableContents(databaseUrl, schema, "categories");

            assertEquals(0, scalarLong(databaseUrl, schema, """
                    SELECT count(*)
                    FROM pg_constraint
                    WHERE conindid = to_regclass('ux_customers_owner_name')
                    """), "V5's customer index must be standalone before V6 replaces it");

            flyway(databaseUrl, schema, "6").migrate();

            assertTrue(scalarBoolean(databaseUrl, schema,
                    "SELECT to_regclass('ux_customers_owner_name') IS NULL"));
            assertFalse(scalarBoolean(databaseUrl, schema,
                    "SELECT to_regclass('ux_customers_owner_name_real_unknown') IS NULL"));
            assertFalse(scalarBoolean(databaseUrl, schema,
                    "SELECT to_regclass('ux_customers_owner_name_demo') IS NULL"));
            assertEquals(7, scalarLong(databaseUrl, schema, "SELECT count(*) FROM customers"));
            assertEquals(6, scalarLong(databaseUrl, schema, "SELECT count(*) FROM orders"));
            assertEquals(realOrderAssociations, realOrderAssociations(databaseUrl, schema));
            assertEquals(existingCustomerFields, existingCustomerFields(databaseUrl, schema));
            assertEquals(existingProducts, tableContents(databaseUrl, schema, "products"));
            assertEquals(existingCategories, tableContents(databaseUrl, schema, "categories"));

            assertEquals(4, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id <= 4 AND customer_provenance = 'UNKNOWN'"),
                    "Every pre-existing profile must retain its ID and become unknown");
            assertEquals(1, scalarLong(databaseUrl, schema, """
                    SELECT count(*) FROM customers
                    WHERE id = 1 AND owner_id = 1 AND customer_provenance = 'UNKNOWN'
                      AND LOWER(BTRIM(name)) = 'aarav mehta'
                    """), "The matching pre-existing profile must remain unknown");
            assertEquals(1, scalarLong(databaseUrl, schema, """
                    SELECT count(*) FROM customers
                    WHERE owner_id = 1 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'aarav mehta'
                    """));
            assertEquals(1, scalarLong(databaseUrl, schema, """
                    SELECT count(*) FROM customers
                    WHERE owner_id = 1 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'diya shah'
                    """));
            assertEquals(1, scalarLong(databaseUrl, schema, """
                    SELECT count(*) FROM customers
                    WHERE owner_id = 2 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'aarav mehta'
                    """));

            long ownerOneDemoAarav = scalarLong(databaseUrl, schema, """
                    SELECT id FROM customers
                    WHERE owner_id = 1 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'aarav mehta'
                    """);
            long ownerOneDemoDiya = scalarLong(databaseUrl, schema, """
                    SELECT id FROM customers
                    WHERE owner_id = 1 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'diya shah'
                    """);
            long ownerTwoDemoAarav = scalarLong(databaseUrl, schema, """
                    SELECT id FROM customers
                    WHERE owner_id = 2 AND customer_provenance = 'DEMO'
                      AND LOWER(BTRIM(name)) = 'aarav mehta'
                    """);
            assertNotEquals(1, ownerOneDemoAarav,
                    "The migrated demo profile must not reuse the existing unknown profile");
            assertNotEquals(ownerOneDemoAarav, ownerTwoDemoAarav,
                    "Profiles with the same name must remain owner-scoped");
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM orders WHERE id = 2 AND customer_id = " + ownerOneDemoAarav));
            assertEquals(ownerOneDemoDiya, scalarLong(databaseUrl, schema,
                    "SELECT customer_id FROM orders WHERE id = 3"));
            assertEquals(ownerOneDemoDiya, scalarLong(databaseUrl, schema,
                    "SELECT customer_id FROM orders WHERE id = 4"));
            assertEquals(ownerTwoDemoAarav, scalarLong(databaseUrl, schema,
                    "SELECT customer_id FROM orders WHERE id = 6"));
            assertEquals(0, scalarLong(databaseUrl, schema, """
                    SELECT count(*)
                    FROM orders o
                    JOIN customers c ON c.id = o.customer_id
                    WHERE o.demo_data = TRUE
                      AND (c.customer_provenance IS DISTINCT FROM 'DEMO'
                           OR c.owner_id IS DISTINCT FROM o.owner_id
                           OR LOWER(BTRIM(c.name)) IS DISTINCT FROM LOWER(BTRIM(o.customer_name)))
                    """), "Demo orders must link only to same-owner demo profiles");

            addRealOrderProtectionFixture(databaseUrl, schema);
            resetDemoData(databaseUrl, schema, 1L);

            Map<Long, Long> associationsAfterReset = realOrderAssociations(databaseUrl, schema);
            for (Map.Entry<Long, Long> association : realOrderAssociations.entrySet()) {
                assertEquals(association.getValue(), associationsAfterReset.get(association.getKey()));
            }
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id = 1 AND customer_provenance = 'UNKNOWN'"),
                    "The pre-existing profile must survive demo reset as unknown");
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id = 2 AND customer_provenance = 'UNKNOWN'"),
                    "The profile linked to a real order must remain unknown");
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id = 90 AND customer_provenance = 'DEMO'"),
                    "Reset must preserve even a demo-marked profile that has a real order");
            assertEquals(0, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id IN ("
                            + ownerOneDemoAarav + ", " + ownerOneDemoDiya + ")"),
                    "Reset should remove only safe demo profiles for the selected owner");
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM customers WHERE id = " + ownerTwoDemoAarav
                            + " AND owner_id = 2 AND customer_provenance = 'DEMO'"),
                    "Reset must not delete another owner's demo profile");
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM orders WHERE id = 7 AND customer_id = 90 AND demo_data = FALSE"));
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM products WHERE id = 1 AND owner_id = 1 AND demo_data = FALSE"));
            assertEquals(0, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM products WHERE id = 2 AND owner_id = 1 AND demo_data = TRUE"));
            assertEquals(1, scalarLong(databaseUrl, schema,
                    "SELECT count(*) FROM products WHERE id = 3 AND owner_id = 2 AND demo_data = TRUE"));
            assertEquals(existingCategories, tableContents(databaseUrl, schema, "categories"));
        } finally {
            try {
                if (schemaCreated) {
                    dropDisposableSchema(databaseUrl, schema);
                }
            } finally {
                databasePassword = null;
            }
        }
    }

    private Flyway flyway(String databaseUrl, String schema, String targetVersion) {
        return Flyway.configure()
                .dataSource(databaseUrl, "postgres", databasePassword)
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(false)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .target(MigrationVersion.fromVersion(targetVersion))
                .load();
    }

    private void createDisposableSchema(String databaseUrl, String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(databaseUrl, "postgres", databasePassword);
             Statement statement = connection.createStatement()) {
            assertEquals("quickcart_v6_test", scalarString(connection, "SELECT current_database()"));
            statement.execute("CREATE SCHEMA \"" + schema + "\"");
        }
    }

    private void dropDisposableSchema(String databaseUrl, String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(databaseUrl, "postgres", databasePassword);
             Statement statement = connection.createStatement()) {
            assertEquals("quickcart_v6_test", scalarString(connection, "SELECT current_database()"));
            statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
        }
    }

    private void seedUsersOrdersAndProducts(String databaseUrl, String schema) throws SQLException {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO app_users (id, name, email, password) VALUES
                        (1, 'Owner One', 'owner-one@example.com', 'test'),
                        (2, 'Owner Two', 'owner-two@example.com', 'test')
                    """);
            statement.execute("""
                    INSERT INTO orders (id, customer_name, category, amount, status, owner_id, demo_data) VALUES
                        (1, 'Rhea Sen', 'Electronics', 20.00, 'COMPLETED', 1, FALSE),
                        (2, ' aARav Mehta ', 'Electronics', 25.00, 'COMPLETED', 1, TRUE),
                        (3, 'dIya shah', 'Fashion', 30.00, 'COMPLETED', 1, TRUE),
                        (4, '  DIYA SHAH ', 'Fashion', 31.00, 'COMPLETED', 1, TRUE),
                        (5, 'aARav mehta', 'Electronics', 40.00, 'COMPLETED', 2, FALSE),
                        (6, 'AARAV MEHTA ', 'Electronics', 41.00, 'COMPLETED', 2, TRUE)
                    """);
            statement.execute("""
                    INSERT INTO products (id, name, sku, category, price, stock, owner_id, demo_data) VALUES
                        (1, 'Real product', 'REAL-1', 'Electronics', 10.00, 5, 1, FALSE),
                        (2, 'Owner one demo product', 'DEMO-1', 'Fashion', 11.00, 4, 1, TRUE),
                        (3, 'Owner two demo product', 'DEMO-2', 'Electronics', 12.00, 3, 2, TRUE)
                    """);
        }
    }

    private void createPreV5Profiles(String databaseUrl, String schema) throws SQLException {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE customers (
                        id BIGSERIAL PRIMARY KEY,
                        name VARCHAR(120) NOT NULL,
                        email VARCHAR(254),
                        address VARCHAR(500),
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        owner_id BIGINT NOT NULL REFERENCES app_users(id)
                    )
                    """);
            statement.execute("""
                    INSERT INTO customers (id, name, email, address, owner_id) VALUES
                        (1, 'Aarav Mehta', 'manual@example.com', 'Manual real profile', 1),
                        (2, 'Rhea Sen', 'rhea@example.com', 'Has a real order', 1),
                        (3, 'Diya Shah', NULL, NULL, 1),
                        (4, 'Aarav Mehta', 'owner-two@example.com', 'Other owner', 2)
                    """);
            statement.execute("ALTER SEQUENCE customers_id_seq RESTART WITH 100");
        }
    }

    private void addRealOrderProtectionFixture(String databaseUrl, String schema) throws SQLException {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO customers (id, name, owner_id, customer_provenance)
                    VALUES (90, 'Real order protection', 1, 'DEMO')
                    """);
            statement.execute("""
                    INSERT INTO orders (id, customer_name, category, amount, status, owner_id, demo_data, customer_id)
                    VALUES (7, 'Real order protection', 'Electronics', 50.00, 'COMPLETED', 1, FALSE, 90)
                    """);
        }
    }

    private void resetDemoData(String databaseUrl, String schema, long ownerId) throws Exception {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM orders WHERE owner_id = " + ownerId + " AND demo_data = TRUE");
            statement.execute("DELETE FROM products WHERE owner_id = " + ownerId + " AND demo_data = TRUE");
        }

        Query deleteQuery = CustomerRepository.class
                .getMethod("deleteDemoProfilesWithoutRealOrders", Long.class)
                .getAnnotation(Query.class);
        String sql = deleteQuery.value().replace(":ownerId", "?");
        try (Connection connection = connection(databaseUrl, schema);
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, ownerId);
            statement.executeUpdate();
        }
    }

    private Connection connection(String databaseUrl, String schema) throws SQLException {
        Connection connection = DriverManager.getConnection(databaseUrl, "postgres", databasePassword);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET search_path TO \"" + schema + "\"");
        } catch (SQLException exception) {
            connection.close();
            throw exception;
        }
        return connection;
    }

    private long scalarLong(String databaseUrl, String schema, String sql) throws SQLException {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private boolean scalarBoolean(String databaseUrl, String schema, String sql) throws SQLException {
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getBoolean(1);
        }
    }

    private String scalarString(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getString(1);
        }
    }

    private Map<Long, Long> realOrderAssociations(String databaseUrl, String schema) throws SQLException {
        Map<Long, Long> associations = new HashMap<>();
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT id, customer_id FROM orders WHERE demo_data = FALSE ORDER BY id")) {
            while (rows.next()) {
                associations.put(rows.getLong("id"), rows.getLong("customer_id"));
            }
        }
        return associations;
    }

    private List<String> existingCustomerFields(String databaseUrl, String schema) throws SQLException {
        List<String> fields = new ArrayList<>();
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, name, owner_id, email, address
                     FROM customers
                     WHERE id <= 5
                     ORDER BY id
                     """)) {
            while (rows.next()) {
                fields.add(rows.getLong("id") + "|" + rows.getString("name") + "|"
                        + rows.getLong("owner_id") + "|" + rows.getString("email") + "|"
                        + rows.getString("address"));
            }
        }
        return fields;
    }

    private String tableContents(String databaseUrl, String schema, String table) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = connection(databaseUrl, schema);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT id, name FROM " + table + " ORDER BY id")) {
            while (resultSet.next()) {
                rows.add(resultSet.getLong("id") + "|" + resultSet.getString("name"));
            }
        }
        return String.join(",", rows);
    }
}
