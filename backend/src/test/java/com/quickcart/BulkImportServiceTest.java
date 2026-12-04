package com.quickcart;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BulkImportServiceTest {
    @Mock private ProductRepository products;
    @Mock private CategoryRepository categories;
    @Mock private OrderRepository orders;
    @Mock private CustomerRepository customers;
    @InjectMocks private BulkImportService imports;

    private final UserEntity owner = new UserEntity("Store owner", "owner@example.com", "password");

    @Test
    void productPreviewReportsExistingAndInFileDuplicateSkus() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, true)).thenReturn(List.of());
        var file = csv("name,sku,category,price,stock\n"
                + "Headphones,A-1,Electronics,99.99,2\n"
                + "Adapter,A-1,Electronics,5.00,1\n");

        var preview = imports.preview(BulkImportService.ImportType.PRODUCTS, file, owner);

        assertEquals(1, preview.validRows());
        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(1).errors().contains("SKU is duplicated in this file"));
    }

    @Test
    void productPreviewChecksSkusUsedByExistingDemoProducts() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, true)).thenReturn(List.of(
                new ProductEntity("Sample", "SKU-1", "Electronics", new java.math.BigDecimal("1.00"), 1, owner, true)));

        var preview = imports.preview(BulkImportService.ImportType.PRODUCTS, csv(
                "name,sku,category,price,stock\nProduct,sku-1,Electronics,2.00,1\n"), owner);

        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().contains("SKU already exists"));
    }

    @Test
    void orderPreviewFlagsOnlyDuplicateRowsInTheUploadedFile() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        var file = csv("customerName,category,amount\n"
                + "Alex,Electronics,25.00\n"
                + "Alex,Electronics,25.00\n"
                + "Alex,Electronics,30.00\n");

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, file, owner);

        assertEquals(2, preview.validRows());
        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(1).errors().contains("Order is duplicated in this file"));
    }

    @Test
    void importDoesNotSaveAnyRowsWhenOneRowIsInvalid() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        when(products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, false)).thenReturn(List.of());
        var file = csv("name,sku,category,price,stock\n"
                + "Headphones,A-1,Electronics,99.99,2\n"
                + "Adapter,A-1,Electronics,5.00,1\n");

        assertThrows(BulkImportService.InvalidImportException.class,
                () -> imports.importCsv(BulkImportService.ImportType.PRODUCTS, file, owner));

        verify(products, never()).saveAll(anyList());
    }

    @Test
    void orderImportCreatesAndAssociatesRealCustomerProfiles() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        when(customers.findByOwnerAndNameAndProvenance(owner, "Alex", CustomerProvenance.REAL))
                .thenReturn(java.util.Optional.empty());
        when(customers.existsByOwnerAndNameAndProvenance(owner, "Alex", CustomerProvenance.UNKNOWN))
                .thenReturn(false);
        when(customers.save(any(CustomerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var file = csv("customerName,category,amount\nAlex,Electronics,25.00\n");

        var result = imports.importCsv(BulkImportService.ImportType.ORDERS, file, owner);

        assertEquals(1, result.importedCount());
        verify(customers).save(argThat(customer -> customer.getProvenance() == CustomerProvenance.REAL));
        verify(orders).saveAll(argThat(rows -> {
            OrderEntity order = rows.iterator().next();
            return order.getCustomer() != null
                    && order.getCustomer().getProvenance() == CustomerProvenance.REAL;
        }));
    }

    @Test
    void orderPreviewDoesNotCreateCustomerProfilesAsASideEffect() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, csv(
                "customerName,category,amount\nAlex,Electronics,25.00\n"), owner);

        assertEquals(1, preview.validRows());
        verify(customers, never()).save(any(CustomerEntity.class));
    }

    @Test
    void orderPreviewRequiresReviewForUnknownCustomerProvenance() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));
        when(customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.UNKNOWN))
                .thenReturn(List.of(new CustomerEntity(
                        "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN)));

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, csv(
                "customerName,category,amount\nLegacy Buyer,Electronics,25.00\n"), owner);

        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().stream()
                .anyMatch(error -> error.contains("unknown provenance")));
        verify(customers, never()).save(any(CustomerEntity.class));
    }

    @Test
    void previewRejectsCategoriesNotOwnedByTheAuthenticatedUser() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, csv(
                "customerName,category,amount\nAlex,Private,25.00\n"), owner);

        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().contains("Category does not belong to this account"));
    }

    @Test
    void invalidOrderPrecisionIsReportedInsteadOfFailingDuringDuplicateDetection() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, csv(
                "customerName,category,amount\nAlex,Electronics,25.001\n"), owner);

        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().stream().anyMatch(error -> error.contains("2 decimal places")));
    }

    @Test
    void previewKeepsUnexpectedDataColumnsInTheErrorReport() {
        when(categories.findAllByOwnerOrderByNameAsc(owner))
                .thenReturn(List.of(new CategoryEntity("Electronics", owner)));

        var preview = imports.preview(BulkImportService.ImportType.ORDERS, csv(
                "customerName,category,amount\nAlex,Electronics,25.00,extra\n"), owner);

        assertEquals("extra", preview.rows().get(0).values().get("extraColumn1"));
    }

    @Test
    void customerPreviewRejectsNormalizedDuplicatesAgainstRealProfiles() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(customers.findAllByOwnerAndProvenanceInOrderByNameAsc(
                owner, List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN)))
                .thenReturn(List.of(new CustomerEntity("Ava Shah", null, null, owner)));

        var preview = imports.preview(BulkImportService.ImportType.CUSTOMERS, csv(
                "name,email,address\n"
                        + " ava shah ,ava@example.com,Somewhere\n"
                        + "Mira Rao,,\n"), owner);

        assertEquals(1, preview.validRows());
        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().contains("Customer already exists"));
        verify(customers, never()).save(any(CustomerEntity.class));
    }

    @Test
    void customerPreviewTreatsUnknownProfilesAsNameConflicts() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(customers.findAllByOwnerAndProvenanceInOrderByNameAsc(
                owner, List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN)))
                .thenReturn(List.of(new CustomerEntity(
                        "Legacy Buyer", null, null, owner, CustomerProvenance.UNKNOWN)));

        var preview = imports.preview(BulkImportService.ImportType.CUSTOMERS, csv(
                "name,email,address\nLegacy Buyer,,\n"), owner);

        assertEquals(1, preview.invalidRows());
        assertTrue(preview.rows().get(0).errors().contains("Customer already exists"));
        verify(customers, never()).saveAll(anyList());
    }

    @Test
    void customerImportCreatesRealProfilesWithoutCreatingOrdersOrTouchingProducts() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(customers.findAllByOwnerAndProvenanceInOrderByNameAsc(
                owner, List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN))).thenReturn(List.of());
        when(customers.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = imports.importCsv(BulkImportService.ImportType.CUSTOMERS, csv(
                "name,email,address\n"
                        + "Mira Rao,mira@example.com,Somewhere\n"
                        + "Aarav Mehta,,\n"), owner);

        assertEquals("customers", result.type());
        assertEquals(2, result.importedCount());
        verify(customers).saveAll(argThat(rows -> {
            List<CustomerEntity> imported = StreamSupport.stream(rows.spliterator(), false).toList();
            return imported.size() == 2 && imported.stream()
                    .allMatch(customer -> customer.getProvenance() == CustomerProvenance.REAL);
        }));
        verify(orders, never()).saveAll(anyList());
        verify(products, never()).saveAll(anyList());
    }

    @Test
    void customerImportRejectsBadEmailAndDuplicateRowsAtomically() {
        when(categories.findAllByOwnerOrderByNameAsc(owner)).thenReturn(List.of());
        when(customers.findAllByOwnerAndProvenanceInOrderByNameAsc(
                owner, List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN))).thenReturn(List.of());

        var preview = imports.preview(BulkImportService.ImportType.CUSTOMERS, csv(
                "name,email,address\n"
                        + "Mira Rao,not-an-email,\n"
                        + " mira rao ,,\n"), owner);

        assertEquals(0, preview.validRows());
        assertEquals(2, preview.invalidRows());
        verify(customers, never()).saveAll(anyList());
    }

    private MockMultipartFile csv(String content) {
        return new MockMultipartFile("file", "records.csv", "text/csv", content.getBytes());
    }
}
