package com.quickcart;

import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class BulkImportService {
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_ROWS = 10_000;
    private static final BigDecimal MAX_DECIMAL = new BigDecimal("9999999999.99");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    public enum ImportType {
        PRODUCTS(List.of("name", "sku", "category", "price", "stock"), List.of("name", "sku", "category", "price", "stock")),
        CATEGORIES(List.of("name"), List.of("name")),
        ORDERS(List.of("customerName", "category", "amount"), List.of("customerName", "category", "amount")),
        CUSTOMERS(List.of("name", "email", "address"), List.of("name"));

        private final List<String> headers;
        private final List<String> requiredHeaders;

        ImportType(List<String> headers, List<String> requiredHeaders) {
            this.headers = headers;
            this.requiredHeaders = requiredHeaders;
        }

        public List<String> headers() {
            return headers;
        }

        public List<String> requiredHeaders() {
            return requiredHeaders;
        }

        public static ImportType fromPath(String value) {
            try {
                return valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Import type must be products, categories, customers or orders");
            }
        }
    }

    public record RowResult(int line, Map<String, String> values, List<String> errors) {}
    public record Preview(String type, int totalRows, int validRows, int invalidRows,
                          boolean canImport, List<String> errors, List<RowResult> rows) {}
    public record ImportResult(String type, int importedCount) {}

    public static class InvalidImportException extends RuntimeException {
        private final Preview preview;

        InvalidImportException(Preview preview) {
            super("The CSV contains validation errors");
            this.preview = preview;
        }

        public Preview preview() {
            return preview;
        }
    }

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final OrderRepository orders;
    private final CustomerRepository customers;

    public BulkImportService(ProductRepository products, CategoryRepository categories, OrderRepository orders,
                             CustomerRepository customers) {
        this.products = products; this.categories = categories; this.orders = orders; this.customers = customers;
    }

    @Transactional(Transactional.TxType.SUPPORTS)
    public Preview preview(ImportType type, MultipartFile file, UserEntity owner) {
        return analyze(type, file, owner).preview();
    }

    @Transactional
    public ImportResult importCsv(ImportType type, MultipartFile file, UserEntity owner) {
        Analysis analysis = analyze(type, file, owner);
        if (!analysis.preview().canImport()) throw new InvalidImportException(analysis.preview());

        switch (type) {
            case CATEGORIES -> categories.saveAll(analysis.categories());
            case PRODUCTS -> products.saveAll(analysis.products());
            case CUSTOMERS -> customers.saveAll(analysis.customers());
            case ORDERS -> {
                Map<String, CustomerEntity> customerCache = new HashMap<>();
                for (OrderEntity order : analysis.orders()) {
                    String key = normalize(order.getCustomerName());
                    CustomerEntity customer = customerCache.computeIfAbsent(key, ignored ->
                            customers.findByOwnerAndNameAndProvenance(
                                            owner, order.getCustomerName(), CustomerProvenance.REAL)
                                    .orElseGet(() -> {
                                        if (customers.existsByOwnerAndNameAndProvenance(
                                                owner, order.getCustomerName(), CustomerProvenance.UNKNOWN)) {
                                            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                    "A customer with unknown provenance has this name; review it before importing orders");
                                        }
                                        return customers.save(new CustomerEntity(
                                                order.getCustomerName(), null, null, owner));
                                    }));
                    order.setCustomer(customer);
                }
                orders.saveAll(analysis.orders());
            }
        }
        return new ImportResult(type.name().toLowerCase(Locale.ROOT), analysis.preview().validRows());
    }

    private Analysis analyze(ImportType type, MultipartFile file, UserEntity owner) {
        String csv = readCsv(file);
        List<CsvParser.CsvRecord> records;
        try {
            records = CsvParser.parse(csv);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
        if (records.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV file is empty");

        List<String> fileErrors = validateHeaders(records.get(0), type);
        if (!fileErrors.isEmpty()) {
            return new Analysis(new Preview(type.name().toLowerCase(Locale.ROOT), 0, 0, 0,
                    false, fileErrors, List.of()), List.of(), List.of(), List.of(), List.of());
        }

        Map<String, Integer> headerIndexes = headerIndexes(records.get(0));
        List<CsvParser.CsvRecord> dataRecords = records.subList(1, records.size()).stream()
                .filter(record -> record.fields().stream().anyMatch(value -> !value.isBlank()))
                .toList();
        if (dataRecords.size() > MAX_ROWS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "CSV may contain at most " + MAX_ROWS + " data rows");
        }
        if (dataRecords.isEmpty()) {
            return new Analysis(new Preview(type.name().toLowerCase(Locale.ROOT), 0, 0, 0,
                    false, List.of("CSV must contain at least one data row"), List.of()),
                    List.of(), List.of(), List.of(), List.of());
        }

        Map<String, String> categoryNames = new HashMap<>();
        categories.findAllByOwnerOrderByNameAsc(owner).forEach(category ->
                categoryNames.put(normalize(category.getName()), category.getName()));
        Set<String> existingCategoryNames = new HashSet<>(categoryNames.keySet());
        Set<String> existingCustomerNames = new HashSet<>();
        if (type == ImportType.CUSTOMERS) {
            customers.findAllByOwnerAndProvenanceInOrderByNameAsc(owner,
                            List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN)).stream()
                    .map(CustomerEntity::getName)
                    .map(BulkImportService::normalize)
                    .forEach(existingCustomerNames::add);
        }
        Set<String> unknownCustomerNames = new HashSet<>();
        if (type == ImportType.ORDERS) {
            customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, CustomerProvenance.UNKNOWN).stream()
                    .map(CustomerEntity::getName)
                    .map(BulkImportService::normalize)
                    .forEach(unknownCustomerNames::add);
        }
        Set<String> seenNames = new HashSet<>();
        Set<String> seenCustomerNames = new HashSet<>();
        Set<String> existingSkus = new HashSet<>();
        if (type == ImportType.PRODUCTS) {
            for (boolean demoData : List.of(false, true)) {
                products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, demoData).stream()
                        .map(ProductEntity::getSku).filter(sku -> sku != null && !sku.isBlank())
                        .map(BulkImportService::normalize).forEach(existingSkus::add);
            }
        }
        Set<String> seenSkus = new HashSet<>();
        Set<String> seenOrders = new HashSet<>();
        List<ProductEntity> productRows = new ArrayList<>();
        List<CategoryEntity> categoryRows = new ArrayList<>();
        List<CustomerEntity> customerRows = new ArrayList<>();
        List<OrderEntity> orderRows = new ArrayList<>();
        List<RowResult> rowResults = new ArrayList<>();
        int validCount = 0;

        for (CsvParser.CsvRecord record : dataRecords) {
            Map<String, String> values = values(record.fields(), headerIndexes, type);
            List<String> errors = new ArrayList<>();
            int expectedColumns = type == ImportType.ORDERS
                    ? (headerIndexes.containsKey("status") ? 4 : 3)
                    : type == ImportType.CUSTOMERS ? headerIndexes.size() : type.headers().size();
            if (record.fields().size() != expectedColumns) {
                errors.add("Expected " + expectedColumns + " columns but found " + record.fields().size());
            }

            switch (type) {
                case CATEGORIES -> {
                    String name = required(values, "name", errors);
                    length(name, "name", 80, errors);
                    String key = normalize(name);
                    if (!key.isEmpty() && !seenNames.add(key)) errors.add("Category is duplicated in this file");
                    else if (!key.isEmpty() && existingCategoryNames.contains(key)) errors.add("Category already exists");
                    if (errors.isEmpty()) categoryRows.add(new CategoryEntity(name, owner));
                }
                case PRODUCTS -> {
                    String name = required(values, "name", errors);
                    length(name, "name", 120, errors);
                    String sku = values.get("sku").trim();
                    length(sku, "sku", 60, errors);
                    if (!sku.isEmpty()) {
                        String skuKey = normalize(sku);
                        if (!seenSkus.add(skuKey)) errors.add("SKU is duplicated in this file");
                        else if (existingSkus.contains(skuKey)) errors.add("SKU already exists");
                    }
                    String category = category(values.get("category"), categoryNames, errors);
                    BigDecimal price = decimal(values.get("price"), "price", new BigDecimal("0.00"), errors);
                    Integer stock = integer(values.get("stock"), errors);
                    if (stock != null && (stock < 0 || stock > 10_000_000)) {
                        errors.add("stock must be between 0 and 10000000");
                    }
                    if (errors.isEmpty()) {
                        productRows.add(new ProductEntity(name, sku.isEmpty() ? null : sku, category,
                                price, stock, owner, false));
                    }
                }
                case CUSTOMERS -> {
                    String name = required(values, "name", errors);
                    length(name, "name", 120, errors);
                    String email = values.get("email");
                    String address = values.get("address");
                    length(email, "email", 254, errors);
                    length(address, "address", 500, errors);
                    if (!email.isBlank() && !EMAIL_PATTERN.matcher(email).matches()) {
                        errors.add("email must be a valid email address");
                    }
                    String customerKey = normalize(name);
                    if (!customerKey.isEmpty()) {
                        if (!seenCustomerNames.add(customerKey)) {
                            errors.add("Customer is duplicated in this file");
                        } else if (existingCustomerNames.contains(customerKey)) {
                            errors.add("Customer already exists");
                        }
                    }
                    if (errors.isEmpty()) {
                        customerRows.add(new CustomerEntity(name, email, address, owner));
                    }
                }
                case ORDERS -> {
                    String customer = required(values, "customerName", errors);
                    length(customer, "customerName", 120, errors);
                    if (unknownCustomerNames.contains(normalize(customer))) {
                        errors.add("Customer profile has unknown provenance; review it before importing orders");
                    }
                    String category = category(values.get("category"), categoryNames, errors);
                    BigDecimal amount = decimal(values.get("amount"), "amount", new BigDecimal("1.00"), errors);
                    String status = values.getOrDefault("status", "").trim();
                    if (status.isEmpty()) status = "COMPLETED";
                    else {
                        status = status.toUpperCase(Locale.ROOT);
                        if (!Set.of("PENDING", "PROCESSING", "COMPLETED", "CANCELLED", "REFUNDED").contains(status)) {
                            errors.add("status must be PENDING, PROCESSING, COMPLETED, CANCELLED or REFUNDED");
                        }
                    }
                    if (amount != null && amount.compareTo(new BigDecimal("1.00")) < 0) {
                        errors.add("amount must be at least 1.00");
                    }
                    if (customer.length() > 0 && !category.isEmpty() && amount != null
                            && amount.stripTrailingZeros().scale() <= 2) {
                        String fingerprint = customer + "\u0000" + normalize(category)
                                + "\u0000" + amount.setScale(2).toPlainString() + "\u0000" + status;
                        if (!seenOrders.add(fingerprint)) errors.add("Order is duplicated in this file");
                    }
                    if (errors.isEmpty()) {
                        orderRows.add(new OrderEntity(customer, category, amount, status, owner, null, false));
                    }
                }
            }

            rowResults.add(new RowResult(record.lineNumber(), values, List.copyOf(errors)));
            if (errors.isEmpty()) validCount++;
        }

        int invalidCount = rowResults.size() - validCount;
        Preview preview = new Preview(type.name().toLowerCase(Locale.ROOT), rowResults.size(), validCount,
                invalidCount, invalidCount == 0, List.of(), List.copyOf(rowResults));
        return new Analysis(preview, productRows, categoryRows, customerRows, orderRows);
    }

    private String readCsv(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a non-empty CSV file");
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV file must not exceed 5 MB");
        }
        try {
            byte[] content = file.getBytes();
            if (content.length > MAX_FILE_BYTES) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV file must not exceed 5 MB");
            }
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV file must use UTF-8 encoding");
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read uploaded CSV file");
        }
    }

    private List<String> validateHeaders(CsvParser.CsvRecord header, ImportType type) {
        List<String> errors = new ArrayList<>();
        List<String> names = header.fields().stream().map(BulkImportService::normalize).toList();
        if (!names.isEmpty() && names.get(0).startsWith("\uFEFF")) {
            names = new ArrayList<>(names);
            names.set(0, names.get(0).substring(1));
        }
        Set<String> expected = type.headers().stream().map(BulkImportService::normalize)
                .collect(java.util.stream.Collectors.toSet());
        Set<String> found = new HashSet<>();
        for (String name : names) {
            if (!found.add(name)) errors.add("Duplicate column header: " + name);
            else if (!expected.contains(name)
                    && !(type == ImportType.ORDERS && name.equals("status"))) {
                errors.add("Unexpected column header: " + name);
            }
        }
        for (String required : type.requiredHeaders()) {
            if (!found.contains(normalize(required))) errors.add("Missing required column: " + required);
        }
        return errors;
    }

    private Map<String, Integer> headerIndexes(CsvParser.CsvRecord header) {
        Map<String, Integer> indexes = new HashMap<>();
        for (int i = 0; i < header.fields().size(); i++) {
            String name = normalize(header.fields().get(i));
            if (i == 0 && name.startsWith("\uFEFF")) name = name.substring(1);
            indexes.put(name, i);
        }
        return indexes;
    }

    private Map<String, String> values(List<String> fields, Map<String, Integer> indexes, ImportType type) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String header : type.headers()) {
            Integer index = indexes.get(normalize(header));
            values.put(header, index != null && index < fields.size() ? fields.get(index).trim() : "");
        }
        if (type == ImportType.ORDERS && indexes.containsKey("status")) {
            int statusIndex = indexes.get("status");
            values.put("status", statusIndex < fields.size() ? fields.get(statusIndex).trim() : "");
        }
        for (int i = type.headers().size(); i < fields.size(); i++) {
            values.put("extraColumn" + (i - type.headers().size() + 1), fields.get(i).trim());
        }
        return values;
    }

    private String required(Map<String, String> values, String key, List<String> errors) {
        String value = values.get(key).trim();
        if (value.isEmpty()) errors.add(key + " is required");
        return value;
    }

    private void length(String value, String key, int maximum, List<String> errors) {
        if (value.length() > maximum) errors.add(key + " must be at most " + maximum + " characters");
    }

    private String category(String value, Map<String, String> categoryNames, List<String> errors) {
        String name = value.trim();
        if (name.isEmpty()) {
            errors.add("category is required");
            return "";
        }
        String canonical = categoryNames.get(normalize(name));
        if (canonical == null) errors.add("Category does not belong to this account");
        return canonical == null ? name : canonical;
    }

    private BigDecimal decimal(String value, String key, BigDecimal minimum, List<String> errors) {
        try {
            BigDecimal number = new BigDecimal(value.trim());
            if (number.compareTo(minimum) < 0) errors.add(key + " must be at least " + minimum.toPlainString());
            if (number.compareTo(MAX_DECIMAL) > 0 || number.stripTrailingZeros().scale() > 2) {
                errors.add(key + " must fit a numeric value with at most 2 decimal places");
            }
            return number;
        } catch (NumberFormatException exception) {
            errors.add(key + " must be a valid decimal number");
            return null;
        }
    }

    private Integer integer(String value, List<String> errors) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException exception) {
            errors.add("stock must be a whole number");
            return null;
        }
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private record Analysis(Preview preview, List<ProductEntity> products,
                            List<CategoryEntity> categories, List<CustomerEntity> customers,
                            List<OrderEntity> orders) {}
}
