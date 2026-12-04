package com.quickcart;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.Inet6Address;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderRepositoryPostgresIntegrationTest {
    private static final String DATABASE_URL_ENV = "QUICKCART_V6_TEST_DATABASE_URL";
    private static final String DATABASE_PASSWORD_ENV = "QUICKCART_V6_TEST_DATABASE_PASSWORD";
    private static final String DISPOSABLE_ENV = "QUICKCART_V6_TEST_DATABASE_DISPOSABLE";
    private static final Pattern LOCAL_TEST_URL = Pattern.compile(
            "^jdbc:postgresql://(localhost|127\\.0\\.0\\.1|\\[::1\\])(?::([1-9][0-9]{0,4}))?/quickcart_v6_test$");

    @Test
    void summarizesOnlyMatchingOwnerAndDataSourceOrders() throws Exception {
        String databaseUrl = System.getenv(DATABASE_URL_ENV);
        Assumptions.assumeTrue(databaseUrl != null && !databaseUrl.isBlank(),
                "Set " + DATABASE_URL_ENV + " to a disposable local PostgreSQL database to run this integration test");
        assertEquals("true", System.getenv(DISPOSABLE_ENV),
                "The integration test requires explicit confirmation that its database is disposable");
        databaseUrl = validateDatabaseUrl(databaseUrl);
        String databasePassword = System.getenv(DATABASE_PASSWORD_ENV);
        assertNotNull(databasePassword == null || databasePassword.isBlank() ? null : databasePassword,
                "Set " + DATABASE_PASSWORD_ENV + " to the local quickcart_v6_test PostgreSQL password");

        String schema = "repository_" + UUID.randomUUID().toString().replace("-", "");
        boolean schemaCreated = false;
        LocalContainerEntityManagerFactoryBean entityManagerFactoryBean = null;
        EntityManager entityManager = null;
        try {
            createDisposableSchema(databaseUrl, databasePassword, schema);
            schemaCreated = true;
            migrateDisposableSchema(databaseUrl, databasePassword, schema);

            entityManagerFactoryBean = createEntityManagerFactory(databaseUrl, databasePassword, schema);
            entityManagerFactoryBean.afterPropertiesSet();
            EntityManagerFactory entityManagerFactory = entityManagerFactoryBean.getObject();
            assertNotNull(entityManagerFactory);
            entityManager = entityManagerFactory.createEntityManager();

            JpaRepositoryFactory repositoryFactory = new JpaRepositoryFactory(entityManager);
            UserRepository users = repositoryFactory.getRepository(UserRepository.class);
            CustomerRepository customers = repositoryFactory.getRepository(CustomerRepository.class);
            OrderRepository orders = repositoryFactory.getRepository(OrderRepository.class);

            EntityTransaction transaction = entityManager.getTransaction();
            transaction.begin();
            try {
                UserEntity owner = users.save(new UserEntity("Owner", "owner@example.test", "password"));
                UserEntity otherOwner = users.save(new UserEntity("Other owner", "other@example.test", "password"));
                CustomerEntity realCustomer = customers.save(new CustomerEntity(
                        "Shared Buyer", null, null, owner, CustomerProvenance.REAL));
                CustomerEntity demoCustomer = customers.save(new CustomerEntity(
                        "Shared Buyer", null, null, owner, CustomerProvenance.DEMO));
                CustomerEntity otherOwnersCustomer = customers.save(new CustomerEntity(
                        "Other buyer", null, null, otherOwner, CustomerProvenance.REAL));

                orders.saveAll(List.of(
                        order("Shared Buyer", owner, realCustomer, false, "COMPLETED", "100.00", "2024-01-01"),
                        order("Shared Buyer", owner, realCustomer, false, "PENDING", "25.00", "2024-01-03"),
                        order("Shared Buyer", owner, realCustomer, false, "CANCELLED", "50.00", "2024-01-04"),
                        order("Shared Buyer", owner, realCustomer, false, "REFUNDED", "75.00", "2024-01-05"),
                        order("Shared Buyer", owner, demoCustomer, true, "COMPLETED", "12.50", "2024-02-01"),
                        order("Shared Buyer", owner, demoCustomer, true, "CANCELLED", "99.00", "2024-02-02"),
                        order("Shared Buyer", owner, demoCustomer, true, "REFUNDED", "88.00", "2024-02-03"),
                        order("Shared Buyer", otherOwner, realCustomer, false, "COMPLETED", "9000.00", "2024-01-06"),
                        order("Other buyer", otherOwner, otherOwnersCustomer,
                                false, "COMPLETED", "777.00", "2024-01-07")));
                entityManager.flush();

                List<Long> customerIds = List.of(
                        realCustomer.getId(), demoCustomer.getId(), otherOwnersCustomer.getId());
                Map<Long, CustomerOrderSummary> realSummaries = orders
                        .summarizeByOwnerAndDemoDataAndCustomerIds(owner, false, customerIds)
                        .stream()
                        .collect(Collectors.toMap(CustomerOrderSummary::customerId, Function.identity()));
                Map<Long, CustomerOrderSummary> demoSummaries = orders
                        .summarizeByOwnerAndDemoDataAndCustomerIds(owner, true, customerIds)
                        .stream()
                        .collect(Collectors.toMap(CustomerOrderSummary::customerId, Function.identity()));

                assertEquals(1, realSummaries.size());
                CustomerOrderSummary realSummary = realSummaries.get(realCustomer.getId());
                assertNotNull(realSummary);
                assertEquals(4L, realSummary.orderCount());
                assertEquals(new BigDecimal("125.00"), realSummary.spent());
                assertEquals(LocalDateTime.parse("2024-01-05T00:00:00"), realSummary.lastOrder());

                assertEquals(1, demoSummaries.size());
                CustomerOrderSummary demoSummary = demoSummaries.get(demoCustomer.getId());
                assertNotNull(demoSummary);
                assertEquals(3L, demoSummary.orderCount());
                assertEquals(new BigDecimal("12.50"), demoSummary.spent());
                assertEquals(LocalDateTime.parse("2024-02-03T00:00:00"), demoSummary.lastOrder());

                assertFalse(realSummaries.containsKey(demoCustomer.getId()));
                assertFalse(demoSummaries.containsKey(realCustomer.getId()));
                assertFalse(realSummaries.containsKey(otherOwnersCustomer.getId()));
                assertFalse(demoSummaries.containsKey(otherOwnersCustomer.getId()));
                transaction.commit();
            } catch (RuntimeException | AssertionError exception) {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                throw exception;
            }
        } finally {
            if (entityManager != null && entityManager.isOpen()) {
                entityManager.close();
            }
            if (entityManagerFactoryBean != null) {
                entityManagerFactoryBean.destroy();
            }
            if (schemaCreated) {
                dropDisposableSchema(databaseUrl, databasePassword, schema);
            }
        }
    }

    private static OrderEntity order(String customerName, UserEntity owner, CustomerEntity customer,
                                     boolean demo, String status, String amount, String orderDate) {
        OrderEntity order = new OrderEntity(customerName, "Books",
                new BigDecimal(amount), status, owner, customer, demo);
        order.setOrderDate(LocalDate.parse(orderDate));
        return order;
    }

    private static LocalContainerEntityManagerFactoryBean createEntityManagerFactory(
            String databaseUrl, String databasePassword, String schema) {
        Properties jpaProperties = new Properties();
        jpaProperties.setProperty("hibernate.default_schema", schema);
        jpaProperties.setProperty("hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        jpaProperties.setProperty("hibernate.hbm2ddl.auto", "validate");

        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(verifiedDataSource(databaseUrl, databasePassword));
        factory.setPackagesToScan("com.quickcart");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaProperties(jpaProperties);
        return factory;
    }

    private static void createDisposableSchema(String databaseUrl, String databasePassword, String schema)
            throws SQLException {
        try (Connection connection = openVerifiedConnection(databaseUrl, databasePassword);
             Statement statement = connection.createStatement()) {
            assertEquals("quickcart_v6_test", currentDatabase(connection));
            statement.execute("CREATE SCHEMA \"" + schema + "\"");
        }
    }

    private static void migrateDisposableSchema(String databaseUrl, String databasePassword, String schema) {
        Flyway.configure()
                .dataSource(verifiedDataSource(databaseUrl, databasePassword))
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(false)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .load()
                .migrate();
    }

    private static void dropDisposableSchema(String databaseUrl, String databasePassword, String schema)
            throws SQLException {
        try (Connection connection = openVerifiedConnection(databaseUrl, databasePassword);
             Statement statement = connection.createStatement()) {
            assertEquals("quickcart_v6_test", currentDatabase(connection));
            statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
        }
    }

    private static String validateDatabaseUrl(String databaseUrl) {
        Matcher matcher = LOCAL_TEST_URL.matcher(databaseUrl);
        assertTrue(matcher.matches(),
                "The integration test only accepts localhost, 127.0.0.1, or [::1] and the quickcart_v6_test database without URL parameters");
        String port = matcher.group(2);
        if (port != null) {
            assertTrue(Integer.parseInt(port) <= 65535, "The PostgreSQL port must be between 1 and 65535");
        }
        String host = matcher.group(1);
        if ("localhost".equals(matcher.group(1))) {
            try {
                InetAddress[] addresses = InetAddress.getAllByName("localhost");
                assertTrue(addresses.length > 0
                                && java.util.Arrays.stream(addresses).allMatch(InetAddress::isLoopbackAddress),
                        "localhost must resolve only to loopback addresses");
                InetAddress address = addresses[0];
                host = address instanceof Inet6Address
                        ? "[" + address.getHostAddress() + "]"
                        : address.getHostAddress();
            } catch (UnknownHostException exception) {
                throw new IllegalArgumentException("localhost must resolve to a loopback address", exception);
            }
        }
        return "jdbc:postgresql://" + host + (port == null ? "" : ":" + port) + "/quickcart_v6_test";
    }

    private static DataSource verifiedDataSource(String databaseUrl, String databasePassword) {
        DriverManagerDataSource target = new DriverManagerDataSource();
        target.setDriverClassName("org.postgresql.Driver");
        target.setUrl(databaseUrl);
        target.setUsername("postgres");
        target.setPassword(databasePassword);
        return new DelegatingDataSource(target) {
            @Override
            public Connection getConnection() throws SQLException {
                return verifyLocalConnection(super.getConnection());
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                return verifyLocalConnection(super.getConnection(username, password));
            }
        };
    }

    private static Connection openVerifiedConnection(String databaseUrl, String databasePassword) throws SQLException {
        return verifyLocalConnection(DriverManager.getConnection(databaseUrl, "postgres", databasePassword));
    }

    private static Connection verifyLocalConnection(Connection connection) throws SQLException {
        try {
            if (!"quickcart_v6_test".equals(currentDatabase(connection))) {
                throw new SQLException("Connected PostgreSQL database is not quickcart_v6_test");
            }

            String serverAddress = serverAddress(connection);
            if (serverAddress == null || serverAddress.isBlank()) {
                throw new SQLException("Connected PostgreSQL server address is missing");
            }

            // PostgreSQL may return inet values with a CIDR suffix, for example 127.0.0.1/32.
            String normalizedAddress = serverAddress.trim();
            int cidrIndex = normalizedAddress.indexOf('/');
            if (cidrIndex >= 0) {
                String prefixLength = normalizedAddress.substring(cidrIndex + 1);
                if (cidrIndex == 0 || normalizedAddress.indexOf('/', cidrIndex + 1) >= 0
                        || !prefixLength.matches("\\d{1,3}")) {
                    throw new SQLException("Connected PostgreSQL server address is malformed");
                }
                normalizedAddress = normalizedAddress.substring(0, cidrIndex);
            }

            // Accept only numeric IP-address characters; never resolve a hostname from database output.
            if (!normalizedAddress.matches("[0-9a-fA-F:.]+")) {
                throw new SQLException("Connected PostgreSQL server address is malformed");
            }

            if (!InetAddress.getByName(normalizedAddress).isLoopbackAddress()) {
                throw new SQLException("Connected PostgreSQL server address is not loopback");
            }
            return connection;
        } catch (UnknownHostException exception) {
            SQLException failure =
                    new SQLException("Could not verify the connected PostgreSQL server address", exception);
            closeAfterVerificationFailure(connection, failure);
            throw failure;
        } catch (SQLException exception) {
            closeAfterVerificationFailure(connection, exception);
            throw exception;
        }
    }

    private static void closeAfterVerificationFailure(Connection connection, SQLException cause) {
        try {
            connection.close();
        } catch (SQLException closeException) {
            cause.addSuppressed(closeException);
        }
    }

    private static String currentDatabase(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT current_database()")) {
            resultSet.next();
            return resultSet.getString(1);
        }
    }

    private static String serverAddress(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT inet_server_addr()::text")) {
            return resultSet.next() ? resultSet.getString(1) : null;
        }
    }
}
