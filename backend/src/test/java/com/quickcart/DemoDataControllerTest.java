package com.quickcart;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.repository.Query;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DemoDataControllerTest {
    @Mock private UserRepository users;
    @Mock private OrderRepository orders;
    @Mock private ProductRepository products;
    @Mock private CategoryRepository categories;
    @Mock private CustomerRepository customers;

    @Test
    void loadCreatesOnlyDemoProvenanceProfilesAndLinksDemoOrders() {
        UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");
        org.springframework.test.util.ReflectionTestUtils.setField(owner, "id", 42L);
        when(users.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(customers.save(org.mockito.ArgumentMatchers.any(CustomerEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        DemoDataController controller = new DemoDataController(users, orders, products, categories, customers);

        controller.load(owner::getEmail);

        ArgumentCaptor<CustomerEntity> customerCaptor = ArgumentCaptor.forClass(CustomerEntity.class);
        verify(customers, times(6)).save(customerCaptor.capture());
        assertTrue(customerCaptor.getAllValues().stream()
                .allMatch(customer -> customer.getProvenance() == CustomerProvenance.DEMO));
        ArgumentCaptor<OrderEntity> orderCaptor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orders, times(12)).save(orderCaptor.capture());
        assertTrue(orderCaptor.getAllValues().stream()
                .allMatch(order -> order.getCustomer().getProvenance() == CustomerProvenance.DEMO
                        && order.isDemoData()));
    }

    @Test
    void resetDeletesDemoOrdersBeforeOnlyDemoProfilesAndPreservesRealProfiles() {
        UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");
        ReflectionTestUtils.setField(owner, "id", 42L);
        when(users.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        DemoDataController controller = new DemoDataController(users, orders, products, categories, customers);
        Principal principal = owner::getEmail;

        controller.reset(principal);

        InOrder deletionOrder = inOrder(orders, products, customers);
        deletionOrder.verify(orders).deleteAllByOwnerAndDemoData(owner, true);
        deletionOrder.verify(products).deleteAllByOwnerAndDemoData(owner, true);
        deletionOrder.verify(customers).deleteDemoProfilesWithoutRealOrders(42L);
        verify(orders, never()).deleteAllByOwnerAndDemoData(owner, false);
        verify(customers, never()).deleteAll();
    }

    @Test
    void resetRepositoryDeleteIsLimitedToDemoProfilesWithoutRealOrders() throws ReflectiveOperationException {
        Query query = CustomerRepository.class
                .getMethod("deleteDemoProfilesWithoutRealOrders", Long.class)
                .getAnnotation(Query.class);
        String sql = query.value().toUpperCase();

        assertTrue(sql.contains("C.OWNER_ID = :OWNERID"));
        assertTrue(sql.contains("C.CUSTOMER_PROVENANCE = 'DEMO'"));
        assertTrue(sql.contains("O.CUSTOMER_ID = C.ID"));
        assertTrue(sql.contains("O.DEMO_DATA = FALSE"));
        assertFalse(sql.contains("O.OWNER_ID = :OWNERID"));
        assertFalse(sql.contains("DELETE FROM ORDERS"));
    }

    @Test
    void resetDeletionQueryCannotDeleteRealCustomerProfiles() throws ReflectiveOperationException {
        Query query = CustomerRepository.class
                .getMethod("deleteDemoProfilesWithoutRealOrders", Long.class)
                .getAnnotation(Query.class);
        String sql = query.value().toUpperCase();

        assertTrue(sql.contains("C.CUSTOMER_PROVENANCE = 'DEMO'"));
        assertFalse(sql.contains("CUSTOMER_PROVENANCE = 'REAL'"));
        assertFalse(sql.contains("CUSTOMER_PROVENANCE = 'UNKNOWN'"));
    }
}
