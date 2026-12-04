package com.quickcart;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApiControllerTest {
    @Mock private UserRepository users;
    @Mock private OrderRepository orders;
    @Mock private ProductRepository products;
    @Mock private CategoryRepository categories;
    @Mock private CustomerRepository customerProfiles;
    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private PasswordEncoder encoder;

    private final UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");
    private final AtomicLong orderIds = new AtomicLong();
    private ApiController controller;
    private Principal principal;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(owner, "id", 1L);
        SecretKey key = new SecretKeySpec("test-secret-key-for-jwt-signing-32".getBytes(), "HmacSHA256");
        controller = new ApiController(users, orders, products, categories, customerProfiles,
                jdbcTemplate, encoder, key, 60_000);
        principal = owner::getEmail;
        when(users.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
    }

    @Test
    void overviewSeparatesProfilesAndUniqueBuyersAndUsesEligibleOrderDenominator() {
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false)).thenReturn(List.of(
                order("Ava Shah", "COMPLETED", "100.00", false),
                order(" ava shah ", "CANCELLED", "50.00", false),
                order("Mira Rao", "REFUNDED", "30.00", false),
                order("Kabir Nair", "PENDING", "25.00", false)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        when(products.countByOwnerAndDemoData(owner, false)).thenReturn(7L);
        when(categories.countByOwner(owner)).thenReturn(4L);
        when(customerProfiles.countByOwnerAndProvenance(owner, CustomerProvenance.REAL)).thenReturn(3L);
        when(orders.countByOwnerAndDemoData(owner, true)).thenReturn(0L);

        Map<String, Object> overview = controller.overview(false, null, null, principal);

        assertEquals(4, overview.get("totalOrders"));
        assertEquals(new BigDecimal("125.00"), overview.get("totalRevenue"));
        assertEquals(new BigDecimal("62.50"), overview.get("averageOrderValue"));
        assertEquals(3L, overview.get("totalCustomerProfiles"));
        assertEquals(3L, overview.get("uniqueBuyers"));
        assertEquals(3L, overview.get("totalCustomers"));
        assertEquals(4L, overview.get("totalCategories"));
        assertEquals(7L, overview.get("totalProducts"));
        verify(customerProfiles).countByOwnerAndProvenance(owner, CustomerProvenance.REAL);
    }

    @Test
    void customersEndpointIncludesRealProfilesWithoutOrdersAndExcludesOtherProvenance() {
        CustomerEntity realCustomer = new CustomerEntity("Manual Buyer", "buyer@example.com", null, owner);
        ReflectionTestUtils.setField(realCustomer, "id", 31L);
        when(customerProfiles.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL))
                .thenReturn(List.of(realCustomer));
        when(orders.summarizeByOwnerAndDemoDataAndCustomerIds(owner, false, List.of(31L)))
                .thenReturn(List.of());

        List<Map<String, Object>> result = controller.customers(false, principal);

        assertEquals(1, result.size());
        assertEquals(31L, result.get(0).get("id"));
        assertEquals("Manual Buyer", result.get(0).get("name"));
        assertEquals("buyer@example.com", result.get(0).get("email"));
        assertEquals("REAL", result.get(0).get("provenance"));
        assertEquals(0, result.get(0).get("orders"));
        assertEquals(BigDecimal.ZERO, result.get(0).get("spent"));
        assertNull(result.get(0).get("last"));
        verify(customerProfiles).findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL);
        verify(customerProfiles, never()).findAllByOwnerAndProvenanceOrderByNameAsc(
                owner, CustomerProvenance.UNKNOWN);
        verify(customerProfiles, never()).findAllByOwnerAndProvenanceOrderByNameAsc(
                owner, CustomerProvenance.DEMO);
        verify(orders).summarizeByOwnerAndDemoDataAndCustomerIds(owner, false, List.of(31L));
    }

    @Test
    void customersEndpointUsesDemoProfilesAndOnlyTheirOwnerScopedDemoOrderSummary() {
        CustomerEntity demoCustomer = new CustomerEntity(
                "Demo Buyer", null, null, owner, CustomerProvenance.DEMO);
        ReflectionTestUtils.setField(demoCustomer, "id", 41L);
        when(customerProfiles.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.DEMO))
                .thenReturn(List.of(demoCustomer));
        when(orders.summarizeByOwnerAndDemoDataAndCustomerIds(owner, true, List.of(41L)))
                .thenReturn(List.of(new CustomerOrderSummary(
                        41L, 2L, new BigDecimal("40.00"), LocalDateTime.parse("2026-01-02T03:04:05"))));

        List<Map<String, Object>> result = controller.customers(true, principal);

        assertEquals(1, result.size());
        assertEquals("DEMO", result.get(0).get("provenance"));
        assertEquals(2, result.get(0).get("orders"));
        assertEquals(new BigDecimal("40.00"), result.get(0).get("spent"));
        assertEquals("2026-01-02T03:04:05", result.get(0).get("last"));
        verify(customerProfiles).findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.DEMO);
        verify(orders).summarizeByOwnerAndDemoDataAndCustomerIds(owner, true, List.of(41L));
    }

    @Test
    void overviewWithNoRealOrdersReturnsTheCompleteZeroMetricsObject() {
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        when(products.countByOwnerAndDemoData(owner, false)).thenReturn(7L);
        when(categories.countByOwner(owner)).thenReturn(4L);
        when(customerProfiles.countByOwnerAndProvenance(owner, CustomerProvenance.REAL)).thenReturn(2L);
        when(orders.countByOwnerAndDemoData(owner, true)).thenReturn(12L);

        Map<String, Object> result = controller.overview(false, null, null, principal);

        assertEquals(0, result.get("totalOrders"));
        assertEquals(BigDecimal.ZERO, result.get("totalRevenue"));
        assertEquals(BigDecimal.ZERO, result.get("averageOrderValue"));
        assertEquals(0L, result.get("uniqueBuyers"));
        assertEquals(2L, result.get("totalCustomerProfiles"));
        assertEquals(7L, result.get("totalProducts"));
        assertEquals(4L, result.get("totalCategories"));
        assertEquals(true, result.get("hasDemoData"));
        assertEquals(List.of(), result.get("categoryRevenue"));
        assertEquals(List.of(), result.get("dailyRevenue"));
        assertEquals(List.of(), result.get("recentOrders"));
    }

    @Test
    void createOrderAssociatesAnExistingRealCustomerAndUsesTheSelectedCategory() {
        CustomerEntity customer = new CustomerEntity("Ava Shah", null, null, owner);
        when(categories.findByOwnerAndNameIgnoreCase(owner, "electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameAndProvenance(owner, "Ava Shah", CustomerProvenance.REAL))
                .thenReturn(Optional.of(customer));
        when(orders.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 21L);
            return order;
        });

        Map<String, Object> result = controller.create(new ApiController.NewOrder(
                " Ava Shah ", "electronics", new BigDecimal("45.25"), "processing", LocalDate.now()), principal);

        assertEquals("Ava Shah", result.get("customerName"));
        assertEquals("Electronics", result.get("category"));
        assertEquals("PROCESSING", result.get("status"));
        assertEquals(false, result.get("demoData"));
        verify(orders).save(argThat(order -> order.getCustomer() == customer
                && !order.isDemoData()
                && order.getCreatedAt().toLocalDate().equals(LocalDate.now())));
        verify(customerProfiles, never()).save(any(CustomerEntity.class));
    }

    @Test
    void createOrderCreatesOnlyARealProfileWhenCustomerDoesNotExist() {
        when(categories.findByOwnerAndNameIgnoreCase(owner, "Electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameAndProvenance(owner, "New Buyer", CustomerProvenance.REAL))
                .thenReturn(Optional.empty());
        when(customerProfiles.existsByOwnerAndNameAndProvenance(
                owner, "New Buyer", CustomerProvenance.UNKNOWN)).thenReturn(false);
        when(customerProfiles.save(any(CustomerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 22L);
            return order;
        });

        controller.create(new ApiController.NewOrder(
                "New Buyer", "Electronics", new BigDecimal("20.00"), null, null), principal);

        verify(customerProfiles).save(argThat(customer -> customer.getProvenance() == CustomerProvenance.REAL
                && customer.getName().equals("New Buyer")));
        verify(orders).save(argThat(order -> order.getCustomer() != null
                && order.getCustomer().getProvenance() == CustomerProvenance.REAL
                && order.getStatus().equals("COMPLETED")));
    }

    @Test
    void createOrderRollsBackTransactionWhenOrderSaveFails() {
        when(categories.findByOwnerAndNameIgnoreCase(owner, "Electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameAndProvenance(owner, "New Buyer", CustomerProvenance.REAL))
                .thenReturn(Optional.empty());
        when(customerProfiles.existsByOwnerAndNameAndProvenance(
                owner, "New Buyer", CustomerProvenance.UNKNOWN)).thenReturn(false);
        when(customerProfiles.save(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.save(any(OrderEntity.class)))
                .thenThrow(new DataIntegrityViolationException("Order persistence failed"));

        RecordingTransactionManager transactionManager = new RecordingTransactionManager();
        CommitAwareSseEmitter emitter = registerCommitAwareEmitter(transactionManager);
        ProxyFactory proxyFactory = new ProxyFactory(controller);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager, new AnnotationTransactionAttributeSource()));
        ApiController transactionalController = (ApiController) proxyFactory.getProxy();

        assertThrows(DataIntegrityViolationException.class, () -> transactionalController.create(
                new ApiController.NewOrder(
                        "New Buyer", "Electronics", new BigDecimal("20.00"), null, null), principal));

        assertEquals(1, transactionManager.rollbacks);
        assertEquals(0, transactionManager.commits);
        assertEquals(-1, emitter.commitsAtSend);
        verify(customerProfiles).save(argThat(customer ->
                customer.getProvenance() == CustomerProvenance.REAL));
        verify(orders).save(any(OrderEntity.class));
    }

    @Test
    void createOrderNotifiesListenersAfterTransactionCommit() {
        when(categories.findByOwnerAndNameIgnoreCase(owner, "Electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameAndProvenance(owner, "New Buyer", CustomerProvenance.REAL))
                .thenReturn(Optional.empty());
        when(customerProfiles.existsByOwnerAndNameAndProvenance(
                owner, "New Buyer", CustomerProvenance.UNKNOWN)).thenReturn(false);
        when(customerProfiles.save(any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 23L);
            return order;
        });

        RecordingTransactionManager transactionManager = new RecordingTransactionManager();
        CommitAwareSseEmitter emitter = registerCommitAwareEmitter(transactionManager);
        ProxyFactory proxyFactory = new ProxyFactory(controller);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager, new AnnotationTransactionAttributeSource()));
        ApiController transactionalController = (ApiController) proxyFactory.getProxy();

        transactionalController.create(new ApiController.NewOrder(
                "New Buyer", "Electronics", new BigDecimal("20.00"), null, null), principal);

        assertEquals(1, transactionManager.commits);
        assertEquals(1, emitter.commitsAtSend);
    }

    @Test
    void createOrderRequiresReviewWhenMatchingCustomerProvenanceIsUnknown() {
        when(categories.findByOwnerAndNameIgnoreCase(owner, "Electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameAndProvenance(
                owner, "Legacy Buyer", CustomerProvenance.REAL)).thenReturn(Optional.empty());
        when(customerProfiles.existsByOwnerAndNameAndProvenance(
                owner, "Legacy Buyer", CustomerProvenance.UNKNOWN)).thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> controller.create(new ApiController.NewOrder(
                "Legacy Buyer", "Electronics", new BigDecimal("20.00"), null, null), principal));

        verify(customerProfiles, never()).save(any(CustomerEntity.class));
        verify(orders, never()).save(any(OrderEntity.class));
    }

    @Test
    void createOrderRejectsFutureDatesAndCategoriesOutsideTheOwnerAccount() {
        assertThrows(ResponseStatusException.class, () -> controller.create(new ApiController.NewOrder(
                "Buyer", "Electronics", new BigDecimal("20.00"), "COMPLETED", LocalDate.now().plusDays(1)), principal));

        when(categories.findByOwnerAndNameIgnoreCase(owner, "Private"))
                .thenReturn(Optional.empty());
        assertThrows(ResponseStatusException.class, () -> controller.create(new ApiController.NewOrder(
                "Buyer", "Private", new BigDecimal("20.00"), "COMPLETED", null), principal));
    }

    private OrderEntity order(String customer, String status, String amount, boolean demo) {
        OrderEntity order = new OrderEntity(customer, "Electronics", new BigDecimal(amount), status, owner, null, demo);
        ReflectionTestUtils.setField(order, "id", orderIds.incrementAndGet());
        return order;
    }

    @SuppressWarnings("unchecked")
    private CommitAwareSseEmitter registerCommitAwareEmitter(RecordingTransactionManager transactionManager) {
        CommitAwareSseEmitter emitter = new CommitAwareSseEmitter(transactionManager);
        Map<Long, CopyOnWriteArrayList<SseEmitter>> clients =
                (Map<Long, CopyOnWriteArrayList<SseEmitter>>) ReflectionTestUtils.getField(controller, "clients");
        clients.put(owner.getId(), new CopyOnWriteArrayList<>(List.of(emitter)));
        return emitter;
    }

    private static class CommitAwareSseEmitter extends SseEmitter {
        private final RecordingTransactionManager transactionManager;
        private int commitsAtSend = -1;

        private CommitAwareSseEmitter(RecordingTransactionManager transactionManager) {
            this.transactionManager = transactionManager;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            commitsAtSend = transactionManager.commits;
        }
    }

    private static class RecordingTransactionManager extends AbstractPlatformTransactionManager {
        private int commits;
        private int rollbacks;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits++;
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks++;
        }
    }
}
