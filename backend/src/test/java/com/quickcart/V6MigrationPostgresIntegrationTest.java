package com.quickcart;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class V6MigrationPostgresIntegrationTest {
    private static final String DATABASE_URL_ENV = "QUICKCART_V6_TEST_DATABASE_URL";
    private static final String DISPOSABLE_ENV = "QUICKCART_V6_TEST_DATABASE_DISPOSABLE";

    @Test
    void migrationPreservesRealRowsAndDeterministicallySeparatesDemoProfiles() throws Exception {
        String databaseUrl = System.getenv(DATABASE_URL_ENV);
        Assumptions.assumeTrue(databaseUrl != null && !databaseUrl.isBlank(),
                "Set " + DATABASE_URL_ENV + " to a disposable local PostgreSQL database to run this integration test");
        assertEquals("true", System.getenv(DISPOSABLE_ENV),
                "The integration test requires explicit confirmation that its database is disposable");
        assertTrue(databaseUrl.matches(
                        "^jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::\\d+)?/quickcart_v6_test(?:\\?.*)?$"),
                "The migration test only accepts the dedicated local quickcart_v6_test database");

        try (Connection connection = DriverManager.getConnection(databaseUrl)) {
            connection.setAutoCommit(false);
            try {
                assertEquals("quickcart_v6_test", scalarString(connection, "SELECT current_database()"));
                String schema = "v6_" + UUID.randomUUID().toString().replace("-", "");
                execute(connection, "CREATE SCHEMA \"" + schema + "\"");
                execute(connection, "SET search_path TO \"" + schema + "\"");
                createV5SchemaAndFixtures(connection);

                assertEquals(0, scalarLong(connection, """
                        SELECT count(*)
                        FROM pg_constraint
                        WHERE conindid = to_regclass('ux_customers_owner_name')
                        """), "V5's index must not be constraint-owned before V6 drops it");

                Map<Long, Long> realOrderAssociations = realOrderAssociations(connection);
                List<String> existingCustomerFields = existingCustomerFields(connection);
                String existingProducts = tableContents(connection, "products");
                String existingCategories = tableContents(connection, "categories");

                executeMigration(connection);

                assertTrue(scalarBoolean(connection, "SELECT to_regclass('ux_customers_owner_name') IS NULL"));
                assertFalse(scalarBoolean(connection, "SELECT to_regclass('ux_customers_owner_name_demo') IS NULL"));
                assertEquals(8, scalarLong(connection, "SELECT count(*) FROM customers"));
                assertEquals(6, scalarLong(connection, "SELECT count(*) FROM orders"));
                assertEquals(realOrderAssociations, realOrderAssociations(connection));
                assertEquals(existingCustomerFields, existingCustomerFields(connection));
                assertEquals(existingProducts, tableContents(connection, "products"));
                assertEquals(existingCategories, tableContents(connection, "categories"));

                assertFalse(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 1"));
                assertFalse(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 2"));
                assertTrue(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 3"));
                assertTrue(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 4"));
                assertTrue(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 5"));
                assertFalse(scalarBoolean(connection, "SELECT demo_data FROM customers WHERE id = 6"));

                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM customers
                        WHERE owner_id = 1 AND demo_data = FALSE
                          AND LOWER(BTRIM(name)) = 'aarav mehta'
                        """));
                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM customers
                        WHERE owner_id = 1 AND demo_data = TRUE
                          AND LOWER(BTRIM(name)) = 'aarav mehta'
                        """));
                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM customers
                        WHERE owner_id = 1 AND demo_data = TRUE
                          AND LOWER(BTRIM(name)) = 'mira rao'
                        """), "The manual zero-order real profile must remain real beside its demo counterpart");
                assertEquals(2, scalarLong(connection, """
                        SELECT count(*) FROM customers
                        WHERE owner_id = 1 AND demo_data = TRUE
                          AND LOWER(BTRIM(name)) = 'diya shah'
                        """), "Existing whitespace variants must not cause another demo profile to be inserted");

                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM orders o
                        JOIN customers c ON c.id = o.customer_id
                        WHERE o.id = 1 AND o.demo_data = FALSE AND c.id = 1 AND c.demo_data = FALSE
                        """));
                assertEquals(0, scalarLong(connection, """
                        SELECT count(*) FROM orders o
                        LEFT JOIN customers c ON c.id = o.customer_id
                        WHERE o.demo_data = TRUE
                          AND (c.id IS NULL OR c.demo_data IS DISTINCT FROM TRUE
                               OR c.owner_id IS DISTINCT FROM o.owner_id
                               OR LOWER(BTRIM(c.name)) IS DISTINCT FROM LOWER(BTRIM(o.customer_name)))
                        """), "Every demo order must link to its owner's normalized-name demo profile");
                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM orders
                        WHERE id = 2 AND customer_id <> 1
                        """), "A demo order sharing a name with a real profile must use its demo counterpart");
                assertEquals(1, scalarLong(connection, """
                        SELECT count(*) FROM orders
                        WHERE id = 3 AND customer_id <> 2
                        """), "A demo order must not attach to a manually created zero-order real profile");
                assertEquals(2, scalarLong(connection, """
                        SELECT count(*) FROM orders
                        WHERE id IN (5, 6) AND customer_id = 4
                        """), "Whitespace-normalized duplicate demo profiles must relink deterministically");
            } finally {
                connection.rollback();
            }
        }
    }

    private void createV5SchemaAndFixtures(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_users (id BIGINT PRIMARY KEY)");
        execute(connection, """
                CREATE TABLE customers (
                    id BIGSERIAL PRIMARY KEY,
                    name VARCHAR(120) NOT NULL,
                    email VARCHAR(254),
                    address VARCHAR(500),
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    owner_id BIGINT NOT NULL REFERENCES app_users(id)
                )
                """);
        execute(connection, """
                CREATE TABLE orders (
                    id BIGINT PRIMARY KEY,
                    customer_name VARCHAR(255) NOT NULL,
                    owner_id BIGINT REFERENCES app_users(id),
                    demo_data BOOLEAN NOT NULL DEFAULT FALSE,
                    customer_id BIGINT REFERENCES customers(id)
                )
                """);
        execute(connection, "CREATE TABLE products (id BIGINT PRIMARY KEY, name VARCHAR(120) NOT NULL)");
        execute(connection, "CREATE TABLE categories (id BIGINT PRIMARY KEY, name VARCHAR(120) NOT NULL)");
        execute(connection, "CREATE UNIQUE INDEX ux_customers_owner_name ON customers (owner_id, LOWER(name))");
        execute(connection, "INSERT INTO app_users (id) VALUES (1), (2)");
        execute(connection, """
                INSERT INTO customers (id, name, owner_id) VALUES
                    (1, 'Aarav Mehta', 1),
                    (2, 'Mira Rao', 1),
                    (3, 'Kabir Nair', 1),
                    (4, 'Diya Shah', 1),
                    (5, ' Diya Shah ', 1),
                    (6, 'Aarav Mehta', 2)
                """);
        execute(connection, "ALTER SEQUENCE customers_id_seq RESTART WITH 100");
        execute(connection, """
                INSERT INTO orders (id, customer_name, owner_id, demo_data, customer_id) VALUES
                    (1, 'Aarav Mehta', 1, FALSE, 1),
                    (2, '  Aarav Mehta ', 1, TRUE, 1),
                    (3, 'Mira Rao', 1, TRUE, NULL),
                    (4, 'Kabir Nair', 1, TRUE, 3),
                    (5, 'Diya Shah', 1, TRUE, 4),
                    (6, ' Diya Shah ', 1, TRUE, 5)
                """);
        execute(connection, "INSERT INTO products VALUES (1, 'Existing product')");
        execute(connection, "INSERT INTO categories VALUES (1, 'Existing category')");
    }

    private void executeMigration(Connection connection) throws IOException, SQLException {
        String path = "db/migration/V6__separate_demo_customer_profiles.sql";
        try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Migration resource not found: " + path);
            }
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (String statement : sql.split(";")) {
                if (!statement.isBlank()) {
                    execute(connection, statement);
                }
            }
        }
    }

    private Map<Long, Long> realOrderAssociations(Connection connection) throws SQLException {
        Map<Long, Long> associations = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT id, customer_id FROM orders WHERE demo_data = FALSE ORDER BY id")) {
            while (rows.next()) {
                associations.put(rows.getLong("id"), rows.getLong("customer_id"));
            }
        }
        return associations;
    }

    private List<String> existingCustomerFields(Connection connection) throws SQLException {
        List<String> fields = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, name, owner_id, email, address
                     FROM customers
                     WHERE id <= 6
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

    private String tableContents(Connection connection, String table) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT id, name FROM " + table + " ORDER BY id")) {
            while (resultSet.next()) {
                rows.add(resultSet.getLong("id") + "|" + resultSet.getString("name"));
            }
        }
        return String.join(",", rows);
    }

    private long scalarLong(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private boolean scalarBoolean(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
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

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
