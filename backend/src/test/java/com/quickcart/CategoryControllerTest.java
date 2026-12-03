package com.quickcart;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryControllerTest {
    @Mock private CategoryRepository categories;
    @Mock private ProductRepository products;
    @Mock private OrderRepository orders;
    @Mock private UserRepository users;

    private final UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");
    private CategoryController controller;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(owner, "id", 7L);
        controller = new CategoryController(categories, products, orders, users);
        when(users.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
    }

    @Test
    void recoversOnlyOwnerCategoriesFromProductsAndOrders() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of(
                new ProductEntity("Existing product", "SKU-1", " Electronics ", BigDecimal.TEN, 4, owner, false)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, true)).thenReturn(List.of());
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false)).thenReturn(List.of(
                new OrderEntity("Buyer", "Home & Living", BigDecimal.TEN, owner, false)));
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, true)).thenReturn(List.of());
        when(categories.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = controller.recover(
                new CategoryController.CategoryRecoveryRequest(false), owner::getEmail);

        assertEquals(2, result.get("recoveredCount"));
        assertEquals(false, result.get("starterCategoriesAvailable"));
        assertEquals(2, result.get("categoryCount"));
        verify(categories).saveAll(org.mockito.ArgumentMatchers.argThat(rows ->
                StreamSupport.stream(rows.spliterator(), false)
                        .map(CategoryEntity::getName).toList()
                        .containsAll(List.of("Electronics", "Home & Living"))));
        verify(products, never()).saveAll(anyList());
        verify(orders, never()).saveAll(anyList());
    }

    @Test
    void recoveryIsIdempotentAndDoesNotDuplicateExistingCategories() {
        CategoryEntity existing = new CategoryEntity("Electronics", owner);
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(), List.of(existing));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of(
                new ProductEntity("Existing product", "SKU-1", " electronics ", BigDecimal.TEN, 4, owner, false)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, true)).thenReturn(List.of());
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false)).thenReturn(List.of());
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, true)).thenReturn(List.of());
        when(categories.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> first = controller.recover(
                new CategoryController.CategoryRecoveryRequest(false), owner::getEmail);
        Map<String, Object> second = controller.recover(
                new CategoryController.CategoryRecoveryRequest(false), owner::getEmail);

        assertEquals(1, first.get("recoveredCount"));
        assertEquals(0, second.get("recoveredCount"));
        verify(categories).saveAll(anyList());
    }

    @Test
    void offersStarterCategoriesOnlyWhenNoCategoriesCanBeRecovered() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, true)).thenReturn(List.of());
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false)).thenReturn(List.of());
        when(orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, true)).thenReturn(List.of());
        when(categories.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> discovery = controller.recover(
                new CategoryController.CategoryRecoveryRequest(false), owner::getEmail);
        Map<String, Object> seeded = controller.recover(
                new CategoryController.CategoryRecoveryRequest(true), owner::getEmail);

        assertTrue((Boolean) discovery.get("starterCategoriesAvailable"));
        assertFalse((Boolean) seeded.get("starterCategoriesAvailable"));
        assertEquals(7, seeded.get("recoveredCount"));
        verify(categories).saveAll(org.mockito.ArgumentMatchers.argThat(rows ->
                StreamSupport.stream(rows.spliterator(), false).count() == 7));
    }
}
