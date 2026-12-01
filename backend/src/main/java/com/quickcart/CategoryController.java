package com.quickcart;

import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    @GetMapping
    public List<Map<String, Object>> list(Principal principal) {
        UserEntity owner = owner(principal);
        return categories.findAllByOwnerOrderByNameAsc(owner).stream()
                .map(category -> view(category, owner)).toList();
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

    private Map<String, Object> view(CategoryEntity category, UserEntity owner) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", category.getId());
        result.put("name", category.getName());
        result.put("productCount", products.countByOwnerAndCategoryIgnoreCase(owner, category.getName()));
        result.put("orderCount", orders.countByOwnerAndCategoryIgnoreCase(owner, category.getName()));
        return result;
    }
}
