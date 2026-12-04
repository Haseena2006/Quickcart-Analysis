package com.quickcart;

import io.jsonwebtoken.Jwts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

@RestController
public class ApiController {
    private final UserRepository users;
    private final OrderRepository orders;
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final CustomerRepository customerProfiles;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder encoder;
    private final SecretKey key;
    private final long expiry;
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> clients = new ConcurrentHashMap<>();

    public ApiController(UserRepository users, OrderRepository orders, ProductRepository products,
                         CategoryRepository categories, CustomerRepository customerProfiles, JdbcTemplate jdbcTemplate,
                         PasswordEncoder encoder, SecretKey key, @Value("${app.jwt.expiration-ms}") long expiry) {
        this.users = users;
        this.orders = orders;
        this.products = products;
        this.categories = categories;
        this.customerProfiles = customerProfiles;
        this.jdbcTemplate = jdbcTemplate;
        this.encoder = encoder;
        this.key = key;
        this.expiry = expiry;
    }

    public record Register(@NotBlank @Size(min = 2, max = 80) String name,
                           @NotBlank @Email @Size(max = 254) String email,
                           @NotBlank @Size(min = 8, max = 72) String password) {}
    public record Login(@NotBlank @Email String email, @NotBlank String password) {}
    public record ProfileUpdate(@NotBlank @Size(min = 2, max = 80) String name) {}
    public record PasswordUpdate(@NotBlank String currentPassword,
                                 @NotBlank @Size(min = 8, max = 72) String newPassword) {}
    public record NewOrder(@NotBlank @Size(min = 2, max = 120) String customerName,
                           @NotBlank @Size(max = 80) String category,
                           @NotNull @DecimalMin("1.00") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                           @Size(max = 20) String status,
                           @PastOrPresent LocalDate orderDate) {}

    @GetMapping("/api/health")
    public Map<String, String> health() {
        jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        return Map.of("status", "UP", "database", "UP", "service", "QuickCart API");
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> register(@Valid @RequestBody Register request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
        UserEntity user = users.save(new UserEntity(request.name().trim(), email, encoder.encode(request.password())));
        DefaultCategories.STARTER.forEach(name -> categories.save(new CategoryEntity(name, user)));
        return authResponse(user);
    }

    @PostMapping("/api/auth/login")
    public Map<String, Object> login(@Valid @RequestBody Login request) {
        UserEntity user = users.findByEmail(request.email().trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
        if (!encoder.matches(request.password(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return authResponse(user);
    }

    @GetMapping("/api/auth/me")
    public Map<String, Object> currentProfile(Principal principal) {
        return userView(currentUser(principal));
    }

    @PutMapping("/api/auth/profile")
    public Map<String, Object> updateProfile(@Valid @RequestBody ProfileUpdate request, Principal principal) {
        UserEntity user = currentUser(principal);
        user.updateName(request.name().trim());
        return userView(users.save(user));
    }

    @PostMapping("/api/auth/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody PasswordUpdate request, Principal principal) {
        UserEntity user = currentUser(principal);
        if (!encoder.matches(request.currentPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
        }
        user.updatePassword(encoder.encode(request.newPassword()));
        users.save(user);
    }

    @GetMapping("/api/dashboard/overview")
    public Map<String, Object> overview(@RequestParam(defaultValue = "false") boolean demo,
                                        @RequestParam(required = false) LocalDate from,
                                        @RequestParam(required = false) LocalDate to,
                                        Principal principal) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be on or before 'to'");
        }
        UserEntity owner = currentUser(principal);
        List<OrderEntity> all = orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, demo);
        LocalDateTime start = from == null ? null : from.atStartOfDay();
        LocalDateTime end = to == null ? null : to.plusDays(1).atStartOfDay();
        List<OrderEntity> selected = all.stream()
                .filter(order -> start == null || !order.getCreatedAt().isBefore(start))
                .filter(order -> end == null || order.getCreatedAt().isBefore(end))
                .toList();
        Set<String> revenueStatuses = Set.of("COMPLETED", "PROCESSING", "PENDING");
        List<OrderEntity> revenueOrders = selected.stream()
                .filter(order -> revenueStatuses.contains(order.getStatus().toUpperCase(Locale.ROOT)))
                .toList();
        BigDecimal revenue = revenueOrders.stream()
                .map(OrderEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        long completed = selected.stream().filter(order -> "COMPLETED".equalsIgnoreCase(order.getStatus())).count();
        long pending = selected.stream().filter(order -> "PENDING".equalsIgnoreCase(order.getStatus())).count();
        long processing = selected.stream().filter(order -> "PROCESSING".equalsIgnoreCase(order.getStatus())).count();
        long cancelled = selected.stream().filter(order -> "CANCELLED".equalsIgnoreCase(order.getStatus())).count();
        long refunded = selected.stream().filter(order -> "REFUNDED".equalsIgnoreCase(order.getStatus())).count();
        long lowStock = products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, demo).stream()
                .filter(product -> product.getStock() > 0 && product.getStock() <= 5).count();
        long outOfStock = products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, demo).stream()
                .filter(product -> product.getStock() == 0).count();
        Map<String, BigDecimal> categoryRevenue = revenueOrders.stream().collect(Collectors.groupingBy(
                OrderEntity::getCategory,
                Collectors.mapping(OrderEntity::getAmount, Collectors.reducing(BigDecimal.ZERO, BigDecimal::add))));
        Map<LocalDate, BigDecimal> days = revenueOrders.stream().collect(Collectors.groupingBy(
                order -> order.getCreatedAt().toLocalDate(), TreeMap::new,
                Collectors.mapping(OrderEntity::getAmount, Collectors.reducing(BigDecimal.ZERO, BigDecimal::add))));
        long productCount = products.countByOwnerAndDemoData(owner, demo);
        long profileCount = customerProfiles.countByOwnerAndProvenance(owner,
                demo ? CustomerProvenance.DEMO : CustomerProvenance.REAL);
        long uniqueBuyers = selected.stream().map(order -> normalizeCustomerName(order.getCustomerName()))
                .filter(name -> !name.isEmpty()).distinct().count();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("totalOrders", selected.size());
        response.put("totalRevenue", revenue);
        response.put("averageOrderValue", revenueOrders.isEmpty() ? BigDecimal.ZERO
                : revenue.divide(BigDecimal.valueOf(revenueOrders.size()), 2, RoundingMode.HALF_UP));
        response.put("totalCustomerProfiles", profileCount);
        response.put("uniqueBuyers", uniqueBuyers);
        response.put("totalCustomers", uniqueBuyers);
        response.put("totalProducts", productCount);
        response.put("totalCategories", categories.countByOwner(owner));
        response.put("completedOrders", completed);
        response.put("pendingOrders", pending);
        response.put("processingOrders", processing);
        response.put("cancelledOrders", cancelled);
        response.put("refundedOrders", refunded);
        response.put("lowStockProducts", lowStock);
        response.put("outOfStockProducts", outOfStock);
        response.put("demoData", demo);
        response.put("hasDemoData", orders.countByOwnerAndDemoData(owner, true) > 0
                || products.countByOwnerAndDemoData(owner, true) > 0);
        response.put("categoryRevenue", categoryRevenue.entrySet().stream()
                .map(entry -> Map.of("category", entry.getKey(), "revenue", entry.getValue())).toList());
        response.put("dailyRevenue", days.entrySet().stream()
                .map(entry -> Map.of("date", entry.getKey().toString(), "revenue", entry.getValue())).toList());
        response.put("recentOrders", selected.stream().limit(10).map(this::orderView).toList());
        return response;
    }

    @GetMapping("/api/orders")
    public List<Map<String, Object>> listOrders(@RequestParam(defaultValue = "true") boolean demo,
                                                Principal principal) {
        return orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(currentUser(principal), demo)
                .stream().limit(100).map(this::orderView).toList();
    }

    @GetMapping("/api/orders/{id}")
    public Map<String, Object> orderDetails(@PathVariable Long id,
                                            @RequestParam(defaultValue = "true") boolean demo,
                                            Principal principal) {
        return orders.findByIdAndOwnerAndDemoData(id, currentUser(principal), demo)
                .map(this::orderView)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @GetMapping("/api/customers")
    public List<Map<String, Object>> customers(@RequestParam(defaultValue = "false") boolean demo,
                                               Principal principal) {
        UserEntity owner = currentUser(principal);
        CustomerProvenance provenance = demo ? CustomerProvenance.DEMO : CustomerProvenance.REAL;
        List<CustomerEntity> profiles =
                customerProfiles.findAllByOwnerAndProvenanceOrderByNameAsc(owner, provenance);
        if (profiles.isEmpty()) {
            return List.of();
        }

        List<Long> customerIds = profiles.stream().map(CustomerEntity::getId).toList();
        Map<Long, CustomerOrderSummary> summaries =
                orders.summarizeByOwnerAndDemoDataAndCustomerIds(owner, demo, customerIds).stream()
                        .collect(Collectors.toMap(CustomerOrderSummary::customerId, summary -> summary));

        return profiles.stream().map(profile -> {
            CustomerOrderSummary summary = summaries.get(profile.getId());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", profile.getId());
            result.put("name", profile.getName());
            result.put("email", profile.getEmail());
            result.put("provenance", profile.getProvenance().name());
            result.put("orders", summary == null ? 0 : Math.toIntExact(summary.orderCount()));
            result.put("spent", summary == null || summary.spent() == null
                    ? BigDecimal.ZERO : summary.spent());
            result.put("last", summary == null || summary.lastOrder() == null
                    ? null : summary.lastOrder().toString());
            return result;
        }).sorted(Comparator.comparing(
                row -> (BigDecimal) row.get("spent"), Comparator.reverseOrder())).toList();
    }

    @PostMapping("/api/orders")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> create(@Valid @RequestBody NewOrder request, Principal principal) {
        UserEntity owner = currentUser(principal);
        if (request.orderDate() != null && request.orderDate().isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Order date cannot be in the future");
        }
        String category = categories.findByOwnerAndNameIgnoreCase(owner, request.category().trim())
                .map(CategoryEntity::getName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Select a category belonging to this account"));
        String status = normalizeOrderStatus(request.status());
        String customerName = request.customerName().trim();
        CustomerEntity customer = customerProfiles.findByOwnerAndNameAndProvenance(
                        owner, customerName, CustomerProvenance.REAL)
                .orElseGet(() -> {
                    if (customerProfiles.existsByOwnerAndNameAndProvenance(
                            owner, customerName, CustomerProvenance.UNKNOWN)) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT,
                                "A customer with unknown provenance has this name; review it before creating an order");
                    }
                    return customerProfiles.save(new CustomerEntity(customerName, null, null, owner));
                });
        OrderEntity order = new OrderEntity(customerName, category,
                request.amount(), status, owner, customer, false);
        order.setOrderDate(request.orderDate());
        OrderEntity saved = orders.save(order);
        notifyOrderCreatedAfterCommit(owner.getId());
        return orderView(saved);
    }

    public record OrderStatusUpdate(@NotBlank @Size(max = 20) String status) {}

    @PutMapping("/api/orders/{id}/status")
    public Map<String, Object> updateOrderStatus(@PathVariable Long id,
                                                  @Valid @RequestBody OrderStatusUpdate request,
                                                  Principal principal) {
        UserEntity owner = currentUser(principal);
        OrderEntity order = orders.findByIdAndOwnerAndDemoData(id, owner, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        order.updateStatus(normalizeOrderStatus(request.status()));
        return orderView(orders.save(order));
    }

    private String normalizeOrderStatus(String status) {
        String normalized = status == null || status.isBlank() ? "COMPLETED" : status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PENDING", "PROCESSING", "COMPLETED", "CANCELLED", "REFUNDED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Status must be PENDING, PROCESSING, COMPLETED, CANCELLED or REFUNDED");
        }
        return normalized;
    }

    private String normalizeCustomerName(String customerName) {
        return customerName.trim().toLowerCase(Locale.ROOT);
    }

    @GetMapping("/api/live/events")
    public SseEmitter live(Principal principal) {
        UserEntity owner = currentUser(principal);
        SseEmitter emitter = new SseEmitter(expiry);
        CopyOnWriteArrayList<SseEmitter> ownerClients = clients.computeIfAbsent(owner.getId(), ignored -> new CopyOnWriteArrayList<>());
        ownerClients.add(emitter);
        Runnable remove = () -> {
            ownerClients.remove(emitter);
            if (ownerClients.isEmpty()) clients.remove(owner.getId(), ownerClients);
        };
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("connected").data("connected"));
        } catch (Exception exception) {
            remove.run();
        }
        return emitter;
    }

    private void notifyOrderCreated(Long ownerId) {
        List<SseEmitter> ownerClients = clients.getOrDefault(ownerId, new CopyOnWriteArrayList<>());
        for (SseEmitter emitter : ownerClients) {
            try {
                emitter.send(SseEmitter.event().name("order-created").data("refresh"));
            } catch (Exception exception) {
                ownerClients.remove(emitter);
            }
        }
    }

    private void notifyOrderCreatedAfterCommit(Long ownerId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            notifyOrderCreated(ownerId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                notifyOrderCreated(ownerId);
            }
        });
    }

    private UserEntity currentUser(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }

    private Map<String, Object> authResponse(UserEntity user) {
        String token = Jwts.builder().subject(user.getEmail()).issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + expiry)).signWith(key).compact();
        return Map.of("token", token, "user", userView(user));
    }

    private Map<String, Object> userView(UserEntity user) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", user.getId());
        response.put("name", user.getName());
        response.put("email", user.getEmail());
        response.put("role", user.getRole().name());
        response.put("createdAt", user.getCreatedAt() == null ? null : user.getCreatedAt().toString());
        return response;
    }

    private Map<String, Object> orderView(OrderEntity order) {
        return Map.of("id", order.getId(), "customerName", order.getCustomerName(),
                "category", order.getCategory(), "amount", order.getAmount(), "status", order.getStatus(),
                "createdAt", order.getCreatedAt().toString(), "demoData", order.isDemoData());
    }
}
