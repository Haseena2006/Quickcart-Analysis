package com.quickcart;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/customer-profiles")
public class CustomerController {
    private final CustomerRepository customers;
    private final OrderRepository orders;
    private final UserRepository users;

    public CustomerController(CustomerRepository customers, OrderRepository orders, UserRepository users) {
        this.customers = customers;
        this.orders = orders;
        this.users = users;
    }

    public record CustomerRequest(@NotBlank @Size(max = 120) String name,
                                  @Email @Size(max = 254) String email,
                                  @Size(max = 500) String address) {}

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean demo,
                                          Principal principal) {
        UserEntity owner = owner(principal);
        return customers.findAllByOwnerAndDemoDataOrderByNameAsc(owner, demo).stream()
                .map(customer -> view(customer, owner, demo)).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CustomerRequest request, Principal principal) {
        UserEntity owner = owner(principal);
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameIgnoreCaseAndDemoData(owner, name, false)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Customer already exists");
        }
        CustomerEntity customer = customers.save(new CustomerEntity(name, request.email(), request.address(), owner));
        return view(customer, owner, false);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request,
                                      Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = customers.findByIdAndOwner(id, owner)
                .filter(existing -> !existing.isDemoData())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameIgnoreCaseAndDemoDataAndIdNot(owner, name, false, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Customer already exists");
        }
        customer.update(name, request.email(), request.address());
        return view(customers.save(customer), owner, false);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id, Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = customers.findByIdAndOwner(id, owner)
                .filter(existing -> !existing.isDemoData())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        long orderCount = orders.countByOwnerAndCustomer(owner, customer);
        if (orderCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete a customer with order history; preserve the historical records");
        }
        customers.delete(customer);
    }

    private Map<String, Object> view(CustomerEntity customer, UserEntity owner, boolean demo) {
        List<OrderEntity> customerOrders =
                orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(owner, customer, demo);
        BigDecimal spent = customerOrders.stream()
                .filter(order -> !Set.of("CANCELLED", "REFUNDED")
                        .contains(order.getStatus().toUpperCase(Locale.ROOT)))
                .map(OrderEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        java.time.LocalDateTime last = customerOrders.stream()
                .map(com.quickcart.OrderEntity::getCreatedAt)
                .max(java.time.LocalDateTime::compareTo).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", customer.getId());
        result.put("name", customer.getName());
        result.put("email", customer.getEmail());
        result.put("address", customer.getAddress());
        result.put("orders", customerOrders.size());
        result.put("spent", spent);
        result.put("last", last == null ? null : last.toString());
        result.put("demoData", customer.isDemoData());
        return result;
    }

    private UserEntity owner(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }
}
