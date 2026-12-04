package com.quickcart;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        CustomerEntity demoCustomer = new CustomerEntity(
                "Aarav Mehta", null, null, owner, CustomerProvenance.DEMO);
        List<OrderEntity> demoOrders = List.of(
                new OrderEntity("Aarav Mehta", "Books", new BigDecimal("40.00"), "COMPLETED", owner, demoCustomer, true),
                new OrderEntity("Aarav Mehta", "Books", new BigDecimal("10.00"), "CANCELLED", owner, demoCustomer, true));
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.DEMO))
                .thenReturn(List.of(demoCustomer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, demoCustomer, true))
                .thenReturn(demoOrders);

        List<Map<String, Object>> result = controller.list(null, CustomerProvenance.DEMO, principal);

        assertEquals(1, result.size());
        assertEquals(2, result.get(0).get("orders"));
        assertEquals(new BigDecimal("40.00"), result.get(0).get("spent"));
        assertEquals("DEMO", result.get(0).get("provenance"));
        verify(customers).findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.DEMO);
        verify(orders).findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, demoCustomer, true);
    }

    @Test
    void legacyDemoParameterStillSelectsRealOrDemoOnly() {
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL))
                .thenReturn(List.of());

        assertEquals(List.of(), controller.list(false, null, principal));
        verify(customers).findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL);
    }

    @Test
    void realViewOnlyQueriesRealProfilesAndRealOrders() {
        CustomerEntity realCustomer = new CustomerEntity("Real Buyer", null, null, owner);
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL))
                .thenReturn(List.of(realCustomer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, realCustomer, false))
                .thenReturn(List.of());

        List<Map<String, Object>> result = controller.list(false, null, principal);

        assertEquals(1, result.size());
        assertEquals("REAL", result.get(0).get("provenance"));
        verify(customers).findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL);
        verify(orders).findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, realCustomer, false);
    }

    @Test
    void manuallyCreatedRealCustomerWithNoOrdersRemainsVisibleWithZeroTotals() {
        CustomerEntity customer = new CustomerEntity("Manual Buyer", null, null, owner);
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.REAL))
                .thenReturn(List.of(customer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false))
                .thenReturn(List.of());

        Map<String, Object> result = controller.list(false, null, principal).get(0);

        assertEquals("Manual Buyer", result.get("name"));
        assertEquals("REAL", result.get("provenance"));
        assertEquals(0, result.get("orders"));
        assertEquals(BigDecimal.ZERO, result.get("spent"));
    }

    @Test
    void unknownViewKeepsRealAndDemoOrderStatisticsSeparate() {
        CustomerEntity customer = new CustomerEntity(
                "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN);
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.UNKNOWN))
                .thenReturn(List.of(customer));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false))
                .thenReturn(List.of(new OrderEntity("Legacy Buyer", "Books", new BigDecimal("80.00"),
                        "COMPLETED", owner, customer, false)));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, true))
                .thenReturn(List.of(new OrderEntity("Legacy Buyer", "Books", new BigDecimal("20.00"),
                        "COMPLETED", owner, customer, true)));

        Map<String, Object> result = controller.list(null, CustomerProvenance.UNKNOWN, principal).get(0);

        assertEquals("UNKNOWN", result.get("provenance"));
        assertEquals(1, result.get("realOrders"));
        assertEquals(new BigDecimal("80.00"), result.get("realSpent"));
        assertEquals(1, result.get("demoOrders"));
        assertEquals(new BigDecimal("20.00"), result.get("demoSpent"));
        assertFalse(result.containsKey("orders"));
        assertFalse(result.containsKey("spent"));
    }

    @Test
    void listingIsScopedToAuthenticatedOwner() {
        UserEntity anotherOwner = new UserEntity("Another owner", "another@example.com", "password");
        when(users.findByEmail(anotherOwner.getEmail())).thenReturn(Optional.of(anotherOwner));
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(
                anotherOwner, CustomerProvenance.REAL)).thenReturn(List.of());

        assertEquals(List.of(), controller.list(false, null, anotherOwner::getEmail));

        verify(customers).findAllByOwnerAndProvenanceOrderByNameAsc(anotherOwner, CustomerProvenance.REAL);
    }

    @Test
    void conflictingLegacyAndProvenanceFiltersAreRejected() {
        assertThrows(ResponseStatusException.class,
                () -> controller.list(false, CustomerProvenance.DEMO, principal));
        assertThrows(ResponseStatusException.class,
                () -> controller.list(false, CustomerProvenance.UNKNOWN, principal));
    }

    @Test
    void creatingCustomerDefaultsItToReal() {
        when(customers.existsByOwnerAndNameAndProvenance(owner, "New Buyer", CustomerProvenance.UNKNOWN))
                .thenReturn(false);
        when(customers.existsByOwnerAndNameAndProvenance(owner, "New Buyer", CustomerProvenance.REAL))
                .thenReturn(false);
        when(customers.save(any(CustomerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
                any(UserEntity.class), any(CustomerEntity.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(List.of());

        Map<String, Object> result = controller.create(
                new CustomerController.CustomerRequest("New Buyer", null, null), principal);

        assertEquals("REAL", result.get("provenance"));
        verify(customers).save(org.mockito.ArgumentMatchers.argThat(
                customer -> customer.getProvenance() == CustomerProvenance.REAL));
    }

    @Test
    void creatingCustomerWithUnknownNameRequiresReview() {
        when(customers.existsByOwnerAndNameAndProvenance(owner, "Legacy Buyer", CustomerProvenance.UNKNOWN))
                .thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> controller.create(
                new CustomerController.CustomerRequest("Legacy Buyer", null, null), principal));

        verify(customers, never()).save(any(CustomerEntity.class));
    }

    @Test
    void confirmingUnknownProfileAsRealIsOwnerScoped() {
        CustomerEntity customer = new CustomerEntity(
                "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(customer));
        when(customers.existsByOwnerAndNameAndProvenanceInAndIdNot(
                owner, "Legacy Buyer", List.of(CustomerProvenance.REAL), 17L)).thenReturn(false);
        when(customers.save(customer)).thenReturn(customer);
        when(orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, false))
                .thenReturn(List.of());

        Map<String, Object> response = controller.confirmReal(17L, principal);

        assertEquals(CustomerProvenance.REAL, customer.getProvenance());
        assertEquals("REAL", response.get("provenance"));
        verify(customers).findByIdAndOwner(17L, owner);
    }

    @Test
    void anotherOwnerCannotConfirmUnknownProfileAndDoesNotModifyIt() {
        UserEntity anotherOwner = new UserEntity("Another owner", "another@example.com", "password");
        CustomerEntity customer = new CustomerEntity(
                "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN);
        when(users.findByEmail(anotherOwner.getEmail())).thenReturn(Optional.of(anotherOwner));
        when(customers.findByIdAndOwner(17L, anotherOwner)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> controller.confirmReal(17L, anotherOwner::getEmail));

        assertEquals(404, exception.getStatusCode().value());
        assertEquals(CustomerProvenance.UNKNOWN, customer.getProvenance());
        verify(customers).findByIdAndOwner(17L, anotherOwner);
        verify(customers, never()).save(any(CustomerEntity.class));
        verify(customers, never()).delete(any(CustomerEntity.class));
    }

    @Test
    void unknownProfilesCannotBeEditedOrDeletedThroughRealCrud() {
        CustomerEntity customer = new CustomerEntity(
                "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(customer));

        assertThrows(ResponseStatusException.class, () -> controller.update(
                17L, new CustomerController.CustomerRequest("Changed", null, null), principal));
        assertThrows(ResponseStatusException.class, () -> controller.delete(17L, principal));

        verify(customers, never()).delete(customer);
    }

    @Test
    void renamingRealCustomerLeavesHistoricalOrderLinkedToOriginalProfile() {
        CustomerEntity originalProfile = new CustomerEntity("Old Name", null, null, owner);
        OrderEntity historicalOrder = new OrderEntity("Old Name", "Books", new BigDecimal("25.00"),
                "COMPLETED", owner, originalProfile, false);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(originalProfile));
        when(customers.existsByOwnerAndNameAndProvenanceInAndIdNot(
                owner, "New Name", List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN), 17L))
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

        assertThrows(ResponseStatusException.class, () -> controller.delete(17L, principal));

        verify(customers, never()).delete(customer);
    }

    @Test
    void deletingOrderlessRealCustomerIsOwnerScoped() {
        CustomerEntity customer = new CustomerEntity("Buyer", null, null, owner);
        when(customers.findByIdAndOwner(17L, owner)).thenReturn(Optional.of(customer));
        when(orders.countByOwnerAndCustomer(owner, customer)).thenReturn(0L);

        controller.delete(17L, principal);

        verify(customers).delete(customer);
        verify(customers).findByIdAndOwner(17L, owner);
    }
}
