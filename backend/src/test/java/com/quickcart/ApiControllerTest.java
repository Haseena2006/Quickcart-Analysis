package com.quickcart;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        when(customerProfiles.countByOwnerAndDemoData(owner, false)).thenReturn(3L);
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
        verify(customerProfiles).countByOwnerAndDemoData(owner, false);
    }

    @Test
    void createOrderAssociatesAnExistingRealCustomerAndUsesTheSelectedCategory() {
        CustomerEntity customer = new CustomerEntity("Ava Shah", null, null, owner);
        when(categories.findByOwnerAndNameIgnoreCase(owner, "electronics"))
                .thenReturn(Optional.of(new CategoryEntity("Electronics", owner)));
        when(customerProfiles.findByOwnerAndNameIgnoreCaseAndDemoData(owner, "Ava Shah", false))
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
        when(customerProfiles.findByOwnerAndNameIgnoreCaseAndDemoData(owner, "New Buyer", false))
                .thenReturn(Optional.empty());
        when(customerProfiles.save(any(CustomerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 22L);
            return order;
        });

        controller.create(new ApiController.NewOrder(
                "New Buyer", "Electronics", new BigDecimal("20.00"), null, null), principal);

        verify(customerProfiles).save(argThat(customer -> !customer.isDemoData()
                && customer.getName().equals("New Buyer")));
        verify(orders).save(argThat(order -> order.getCustomer() != null
                && !order.getCustomer().isDemoData()
                && order.getStatus().equals("COMPLETED")));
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
}
