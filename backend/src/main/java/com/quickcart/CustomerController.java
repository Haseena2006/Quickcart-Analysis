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
    private static final List<CustomerProvenance> BUSINESS_PROVENANCE =
            List.of(CustomerProvenance.REAL, CustomerProvenance.UNKNOWN);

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
    public List<Map<String, Object>> list(
            @RequestParam(required = false) Boolean demo,
            @RequestParam(required = false) CustomerProvenance provenance,
            Principal principal) {
        CustomerProvenance source = resolveSource(demo, provenance);
        UserEntity owner = owner(principal);
        return customers.findAllByOwnerAndProvenanceOrderByNameAsc(owner, source).stream()
                .map(customer -> view(customer, owner)).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CustomerRequest request, Principal principal) {
        UserEntity owner = owner(principal);
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameAndProvenance(owner, name, CustomerProvenance.UNKNOWN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A customer with unknown provenance has this name; review it before creating a real profile");
        }
        if (customers.existsByOwnerAndNameAndProvenance(owner, name, CustomerProvenance.REAL)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Customer already exists");
        }
        CustomerEntity customer = customers.save(new CustomerEntity(name, request.email(), request.address(), owner));
        return view(customer, owner);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request,
                                      Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = realCustomer(id, owner);
        String name = request.name().trim();
        if (customers.existsByOwnerAndNameAndProvenanceInAndIdNot(owner, name, BUSINESS_PROVENANCE, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A real or unclassified customer with this name already exists");
        }
        customer.update(name, request.email(), request.address());
        return view(customers.save(customer), owner);
    }

    @PostMapping("/{id}/confirm-real")
    @Transactional
    public Map<String, Object> confirmReal(@PathVariable Long id, Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = customers.findByIdAndOwner(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        if (customer.getProvenance() != CustomerProvenance.UNKNOWN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only an unknown customer profile can be confirmed as real");
        }
        if (customers.existsByOwnerAndNameAndProvenanceInAndIdNot(
                owner, customer.getName(), List.of(CustomerProvenance.REAL), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A real customer with this name already exists");
        }
        customer.confirmAsReal();
        return view(customers.save(customer), owner);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id, Principal principal) {
        UserEntity owner = owner(principal);
        CustomerEntity customer = realCustomer(id, owner);
        long orderCount = orders.countByOwnerAndCustomer(owner, customer);
        if (orderCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete a customer with order history; preserve the historical records");
        }
        customers.delete(customer);
    }

    private CustomerEntity realCustomer(Long id, UserEntity owner) {
        return customers.findByIdAndOwner(id, owner)
                .filter(existing -> existing.getProvenance() == CustomerProvenance.REAL)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
    }

    private Map<String, Object> view(CustomerEntity customer, UserEntity owner) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", customer.getId());
        result.put("name", customer.getName());
        result.put("email", customer.getEmail());
        result.put("address", customer.getAddress());
        result.put("provenance", customer.getProvenance().name());

        if (customer.getProvenance() == CustomerProvenance.UNKNOWN) {
            putOrderStats(result, "real", orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
                    owner, customer, false));
            putOrderStats(result, "demo", orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
                    owner, customer, true));
        } else {
            boolean demo = customer.getProvenance() == CustomerProvenance.DEMO;
            putOrderStats(result, "", orders.findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
                    owner, customer, demo));
        }
        return result;
    }

    private void putOrderStats(Map<String, Object> result, String prefix, List<OrderEntity> customerOrders) {
        BigDecimal spent = customerOrders.stream()
                .filter(order -> !Set.of("CANCELLED", "REFUNDED")
                        .contains(order.getStatus().toUpperCase(Locale.ROOT)))
                .map(OrderEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        java.time.LocalDateTime last = customerOrders.stream()
                .map(OrderEntity::getCreatedAt)
                .max(java.time.LocalDateTime::compareTo).orElse(null);
        result.put(prefix.isEmpty() ? "orders" : prefix + "Orders", customerOrders.size());
        result.put(prefix.isEmpty() ? "spent" : prefix + "Spent", spent);
        result.put(prefix.isEmpty() ? "last" : prefix + "Last", last == null ? null : last.toString());
    }

    private CustomerProvenance resolveSource(Boolean demo, CustomerProvenance provenance) {
        if (provenance == null) {
            return Boolean.TRUE.equals(demo) ? CustomerProvenance.DEMO : CustomerProvenance.REAL;
        }
        if (demo != null && (provenance == CustomerProvenance.UNKNOWN
                || (provenance == CustomerProvenance.DEMO) != demo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Use either demo or provenance, not conflicting values");
        }
        return provenance;
    }

    private UserEntity owner(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }
}
