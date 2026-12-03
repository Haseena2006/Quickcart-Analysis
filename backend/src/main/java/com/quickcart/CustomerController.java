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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    public List<Map<String, Object>> list(Principal principal) {
        UserEntity owner = owner(principal);
        return customers.findAllByOwnerOrderByNameAsc(owner).stream()
                .map(customer -> view(customer, owner)).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CustomerRequest request, Principal principal) {
        UserEntity owner = owner(principal);
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameIgnoreCase(owner, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Customer already exists");
        }
        return view(customers.save(new CustomerEntity(name, request.email(), request.address(), owner)), owner);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request,
                                      Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = customers.findByIdAndOwner(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameIgnoreCaseAndIdNot(owner, name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Customer already exists");
        }
        customer.update(name, request.email(), request.address());
        return view(customers.save(customer), owner);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id, Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = customers.findByIdAndOwner(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        long orderCount = orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false).stream()
                .filter(order -> order.getCustomerName().equalsIgnoreCase(customer.getName())).count();
        if (orderCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete a customer with order history; preserve the historical records");
        }
        customers.delete(customer);
    }

    private Map<String, Object> view(CustomerEntity customer, UserEntity owner) {
        List<com.quickcart.OrderEntity> customerOrders =
                orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, false).stream()
                        .filter(order -> order.getCustomerName().equalsIgnoreCase(customer.getName())).toList();
        java.math.BigDecimal spent = customerOrders.stream()
                .map(com.quickcart.OrderEntity::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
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
        return result;
    }

    private UserEntity owner(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }
}
