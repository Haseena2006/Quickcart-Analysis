package com.quickcart;

import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {
    private final CategoryRepository categories;
    private final ProductRepository products;
    private final OrderRepository orders;
    private final UserRepository users;

    public CategoryController(CategoryRepository categories, ProductRepository products,
                              OrderRepository orders, UserRepository users) {
        this.categories = categories;
        this.products = products;
        this.orders = orders;
        this.users = users;
    }

    public record CategoryRequest(@NotBlank @Size(max = 80) String name) {}
    public record CategoryRecoveryRequest(boolean useStarterCategories) {}

    @GetMapping
    public List<Map<String, Object>> list(Principal principal) {
        UserEntity owner = owner(principal);
        return categories.findAllByOwnerOrderByNameAsc(owner).stream()
                .map(category -> view(category, owner)).toList();
    }

    @PostMapping("/recover")
    @Transactional
    public Map<String, Object> recover(@RequestBody(required = false) CategoryRecoveryRequest request,
                                       Principal principal) {
        UserEntity owner = owner(principal);
        List<CategoryEntity> existing = categories.findAllByOwnerOrderByNameAsc(owner);
        Map<String, String> candidates = new LinkedHashMap<>();

        for (boolean demoData : List.of(false, true)) {
            products.findAllByOwnerAndDemoDataOrderByIdDesc(owner, demoData)
                    .forEach(product -> addCandidate(candidates, product.getCategory()));
            orders.findAllByOwnerAndDemoDataOrderByCreatedAtDesc(owner, demoData)
                    .forEach(order -> addCandidate(candidates, order.getCategory()));
        }

        Set<String> existingNames = new LinkedHashSet<>();
        existing.forEach(category -> existingNames.add(normalize(category.getName())));
        List<CategoryEntity> missing = new ArrayList<>();
        for (Map.Entry<String, String> candidate : candidates.entrySet()) {
            if (existingNames.add(candidate.getKey())) {
                missing.add(new CategoryEntity(candidate.getValue(), owner));
            }
        }

        boolean starterCategoriesAvailable = candidates.isEmpty() && existing.isEmpty();
        boolean starterCategoriesAdded = false;
        if (starterCategoriesAvailable && request != null && request.useStarterCategories()) {
            DefaultCategories.STARTER.forEach(name -> {
                if (existingNames.add(normalize(name))) {
                    missing.add(new CategoryEntity(name, owner));
                }
            });
            starterCategoriesAdded = !missing.isEmpty();
            starterCategoriesAvailable = false;
        }

        List<CategoryEntity> saved = missing.isEmpty() ? List.of() : categories.saveAll(missing);
        return Map.of(
                "recoveredCount", saved.size(),
                "categoryCount", existing.size() + saved.size(),
                "starterCategoriesAvailable", starterCategoriesAvailable,
                "starterCategoriesAdded", starterCategoriesAdded);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CategoryRequest request, Principal principal) {
        UserEntity owner = owner(principal);
        String name = cleanName(request.name());
        if (categories.existsByOwnerAndNameIgnoreCase(owner, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists");
        }
        return view(categories.save(new CategoryEntity(name, owner)), owner);
    }

    @PutMapping("/{id}")
    @Transactional
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody CategoryRequest request,
                                      Principal principal) {
        UserEntity owner = owner(principal);
        CategoryEntity category = categories.findByIdAndOwner(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        String name = cleanName(request.name());
        if (categories.existsByOwnerAndNameIgnoreCaseAndIdNot(owner, name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists");
        }
        if (!category.getName().equals(name)) {
            products.renameCategory(owner, category.getName(), name);
            orders.renameCategory(owner, category.getName(), name);
            category.rename(name);
        }
        return view(categories.save(category), owner);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id, Principal principal) {
        UserEntity owner = owner(principal);
        CategoryEntity category = categories.findByIdAndOwner(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        if (products.countByOwnerAndCategoryIgnoreCase(owner, category.getName()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete category while products are assigned to it; reassign the products first");
        }
        if (orders.countByOwnerAndCategoryIgnoreCase(owner, category.getName()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete category referenced by orders; rename it to preserve revenue history");
        }
        categories.delete(category);
    }

    private UserEntity owner(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }

    private String cleanName(String name) {
        return name.trim();
    }

    private void addCandidate(Map<String, String> candidates, String rawName) {
        if (rawName == null || rawName.isBlank()) return;
        String name = rawName.trim();
        if (name.length() > 255) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A category value exceeds the database's supported length and cannot be recovered automatically");
        }
        candidates.putIfAbsent(normalize(name), name);
    }

    private String normalize(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private Map<String, Object> view(CategoryEntity category, UserEntity owner) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", category.getId());
        result.put("name", category.getName());
        result.put("productCount", products.countByOwnerAndCategoryIgnoreCase(owner, category.getName()));
        result.put("orderCount", orders.countByOwnerAndCategoryIgnoreCase(owner, category.getName()));
        return result;
    }
}
