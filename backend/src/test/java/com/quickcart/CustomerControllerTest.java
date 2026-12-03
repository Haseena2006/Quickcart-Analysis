package com.quickcart;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerControllerTest {
    @Mock private CustomerRepository customers;
    @Mock private OrderRepository orders;
    @Mock private UserRepository users;

    private final UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");
    private CustomerController controller;
    private Principal principal;

    @BeforeEach
    void setUp() {
        controller = new CustomerController(customers, orders, users);
        principal = owner::getEmail;
        lenient().when(users.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
    }

    @Test
    void demoViewOnlyQueriesDemoProfilesAndDemoOrders() {
        CustomerEntity demoCustomer = new CustomerEntity("Aarav Mehta", null, null, owner, true);
        List<OrderEntity> demoOrders = List.of(
                new OrderEntity("Aarav Mehta", "Books", new BigDecimal("40.00"), "COMPLETED", owner, demoCustomer, true),
                new OrderEntity("Aarav Mehta", "Books", new BigDecimal("10.00"), "CANCELLED", owner, demoCustomer, true));
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, true)).thenReturn(List.of(demoCustomer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, demoCustomer, true))
                .thenReturn(demoOrders);

        List<Map<String, Object>> result = controller.list(true, principal);

        assertEquals(1, result.size());
        assertEquals(2, result.get(0).get("orders"));
        assertEquals(new BigDecimal("40.00"), result.get(0).get("spent"));
        assertEquals(true, result.get(0).get("demoData"));
        verify(customers).findAllByOwnerAndDemoDataOrderByNameAsc(owner, true);
        verify(orders).findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, demoCustomer, true);
    }

    @Test
    void realViewOnlyQueriesRealProfilesAndRealOrders() {
        CustomerEntity realCustomer = new CustomerEntity("Real Buyer", null, null, owner);
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, false)).thenReturn(List.of(realCustomer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, realCustomer, false))
                .thenReturn(List.of());

        List<Map<String, Object>> result = controller.list(false, principal);

        assertEquals(1, result.size());
        assertEquals(false, result.get(0).get("demoData"));
        verify(customers).findAllByOwnerAndDemoDataOrderByNameAsc(owner, false);
        verify(orders).findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, realCustomer, false);
    }

    @Test
    void manuallyCreatedRealCustomerWithNoOrdersRemainsVisibleWithZeroTotals() {
        CustomerEntity customer = new CustomerEntity("Manual Buyer", null, null, owner);
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, false)).thenReturn(List.of(customer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false))
                .thenReturn(List.of());

        Map<String, Object> result = controller.list(false, principal).get(0);

        assertEquals("Manual Buyer", result.get("name"));
        assertEquals(false, result.get("demoData"));
        assertEquals(0, result.get("orders"));
        assertEquals(BigDecimal.ZERO, result.get("spent"));
    }

    @Test
    void realProfileWithDemoCustomerNameRemainsInRealView() {
        CustomerEntity realCustomer = new CustomerEntity("Aarav Mehta", null, null, owner);
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, false)).thenReturn(List.of(realCustomer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, realCustomer, false))
                .thenReturn(List.of());

        Map<String, Object> result = controller.list(false, principal).get(0);

        assertEquals("Aarav Mehta", result.get("name"));
        assertEquals(false, result.get("demoData"));
        assertEquals(0, result.get("orders"));
    }

    @Test
    void customerOrderCountUsesSelectedSourceAndRevenueExcludesCancelledAndRefunded() {
        CustomerEntity customer = new CustomerEntity("Buyer", null, null, owner);
        List<OrderEntity> realOrders = List.of(
                new OrderEntity("Buyer", "Books", new BigDecimal("100.00"), "COMPLETED", owner, customer, false),
                new OrderEntity("Buyer", "Books", new BigDecimal("50.00"), "PROCESSING", owner, customer, false),
                new OrderEntity("Buyer", "Books", new BigDecimal("30.00"), "CANCELLED", owner, customer, false),
                new OrderEntity("Buyer", "Books", new BigDecimal("20.00"), "REFUNDED", owner, customer, false));
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, false)).thenReturn(List.of(customer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false))
                .thenReturn(realOrders);

        Map<String, Object> result = controller.list(false, principal).get(0);

        assertEquals(4, result.get("orders"));
        assertEquals(new BigDecimal("150.00"), result.get("spent"));
        verify(orders).findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false);
    }

    @Test
    void listingIsScopedToAuthenticatedOwner() {
        UserEntity anotherOwner = new UserEntity("Another owner", "another@example.com", "password");
        when(users.findByEmail(anotherOwner.getEmail())).thenReturn(Optional.of(anotherOwner));
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(anotherOwner, false)).thenReturn(List.of());

        assertEquals(List.of(), controller.list(false, anotherOwner::getEmail));

        verify(customers).findAllByOwnerAndDemoDataOrderByNameAsc(anotherOwner, false);
    }

    @Test
    void demoListingIsScopedToAuthenticatedOwner() {
        UserEntity anotherOwner = new UserEntity("Another owner", "another@example.com", "password");
        when(users.findByEmail(anotherOwner.getEmail())).thenReturn(Optional.of(anotherOwner));
        when(customers.findAllByOwnerAndDemoDataOrderByNameAsc(anotherOwner, true)).thenReturn(List.of());

        assertEquals(List.of(), controller.list(true, anotherOwner::getEmail));

        verify(customers).findAllByOwnerAndDemoDataOrderByNameAsc(anotherOwner, true);
    }

    @Test
    void creatingCustomerDefaultsItToReal() {
        when(customers.existsByOwnerAndNameIgnoreCaseAndDemoData(owner, "New Buyer", false)).thenReturn(false);
        when(customers.save(any(CustomerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
                any(UserEntity.class), any(CustomerEntity.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(List.of());

        Map<String, Object> result = controller.create(
                new CustomerController.CustomerRequest("New Buyer", null, null), principal);

        assertEquals(false, result.get("demoData"));
        verify(customers).save(any(CustomerEntity.class));
    }

    @Test
    void renamingRealCustomerLeavesHistoricalOrderLinkedToOriginalProfile() {
        CustomerEntity originalProfile = new CustomerEntity("Old Name", null, null, owner);
        OrderEntity historicalOrder = new OrderEntity("Old Name", "Books", new BigDecimal("25.00"),
                "COMPLETED", owner, originalProfile, false);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(originalProfile));
        when(customers.existsByOwnerAndNameIgnoreCaseAndDemoDataAndIdNot(owner, "New Name", false, 17L))
                .thenReturn(false);
        when(customers.save(originalProfile)).thenReturn(originalProfile);
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, originalProfile, false))
                .thenReturn(List.of(historicalOrder));

        controller.update(17L, new CustomerController.CustomerRequest("New Name", null, null), principal);

        assertEquals("New Name", originalProfile.getName());
        assertEquals("Old Name", historicalOrder.getCustomerName());
        org.junit.jupiter.api.Assertions.assertSame(originalProfile, historicalOrder.getCustomer());
    }

    @Test
    void deletingCustomerWithAnyOrderHistoryIsRejected() {
        CustomerEntity customer = new CustomerEntity("Buyer", null, null, owner);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(customer));
        when(orders.countByOwnerAndCustomer(owner, customer)).thenReturn(1L);

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.delete(17L, principal));

        verify(customers, never()).delete(customer);
    }

    @Test
    void deletingOrderlessCustomerIsOwnerScoped() {
        CustomerEntity customer = new CustomerEntity("Buyer", null, null, owner);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(customer));
        when(orders.countByOwnerAndCustomer(owner, customer)).thenReturn(0L);

        controller.delete(17L, principal);

        verify(customers).delete(customer);
        verify(customers).findByIdAndOwner(17L, owner);
    }
}
