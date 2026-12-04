package com.quickcart;

import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/demo-data")
public class DemoDataController {
    private final UserRepository users;
    private final OrderRepository orders;
    private final ProductRepository products;
    private final CategoryRepository categoryRepository;
    private final CustomerRepository customers;

    public DemoDataController(UserRepository users, OrderRepository orders, ProductRepository products,
                              CategoryRepository categories, CustomerRepository customers) {
        this.users = users;
        this.orders = orders;
        this.products = products;
        this.categoryRepository = categories;
        this.customers = customers;
    }

    @PostMapping
    @Transactional
    public Map<String, Object> load(Principal principal) {
        UserEntity owner = currentUser(principal);
        if (orders.countByOwnerAndDemoData(owner, true) > 0 || products.countByOwnerAndDemoData(owner, true) > 0) {
            return result(owner, true);
        }
        String[] names = {"Wireless Headphones", "Everyday Backpack", "Ceramic Coffee Set", "Running Shoes", "Desk Lamp"};
        String[] categories = {"Electronics", "Fashion", "Home & Living", "Sports", "Home & Living"};
        for (String category : Arrays.stream(categories).distinct().toList()) {
            if (!categoryRepository.existsByOwnerAndNameIgnoreCase(owner, category)) {
                categoryRepository.save(new CategoryEntity(category, owner));
            }
        }
        BigDecimal[] prices = {new BigDecimal("2499.00"), new BigDecimal("1899.00"), new BigDecimal("1299.00"),
                new BigDecimal("3299.00"), new BigDecimal("899.00")};
        for (int i = 0; i < names.length; i++) {
            products.save(new ProductEntity(names[i], "DEMO-" + owner.getId() + "-" + (i + 1),
                    categories[i], prices[i], 20 + i * 5, owner, true));
        }
        String[] customerNames = {"Aarav Mehta", "Diya Shah", "Kabir Nair", "Mira Rao", "Ishaan Kapoor", "Anaya Das"};
        List<CustomerEntity> demoCustomers = Arrays.stream(customerNames)
                .map(name -> this.customers.findByOwnerAndNameAndProvenance(
                                owner, name, CustomerProvenance.DEMO)
                        .orElseGet(() -> this.customers.save(new CustomerEntity(
                                name, null, null, owner, CustomerProvenance.DEMO))))
                .toList();
        for (int i = 0; i < 12; i++) {
            int customerIndex = i % demoCustomers.size();
            orders.save(new OrderEntity(demoCustomers.get(customerIndex).getName(), categories[i % categories.length],
                    new BigDecimal(799 + (i * 371) % 4200), "COMPLETED", owner,
                    demoCustomers.get(customerIndex), true));
        }
        return result(owner, false);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void reset(Principal principal) {
        UserEntity owner = currentUser(principal);
        orders.deleteAllByOwnerAndDemoData(owner, true);
        products.deleteAllByOwnerAndDemoData(owner, true);
        customers.deleteDemoProfilesWithoutRealOrders(owner.getId());
    }

    private Map<String, Object> result(UserEntity owner, boolean alreadyLoaded) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("alreadyLoaded", alreadyLoaded);
        response.put("orders", orders.countByOwnerAndDemoData(owner, true));
        response.put("products", products.countByOwnerAndDemoData(owner, true));
        response.put("label", "Demo data — not real sales");
        return response;
    }

    private UserEntity currentUser(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }
}
