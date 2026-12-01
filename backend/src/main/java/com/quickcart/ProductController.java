package com.quickcart;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductRepository products;
    private final UserRepository users;
    private final CategoryRepository categories;
    public ProductController(ProductRepository products, UserRepository users, CategoryRepository categories){
        this.products=products;this.users=users;this.categories=categories;
    }
    public record ProductRequest(@NotBlank @Size(max=120) String name, @Size(max=60) String sku,
       @NotBlank @Size(max=80) String category, @NotNull @DecimalMin("0.00") BigDecimal price,
       @NotNull @Min(0) @Max(10000000) Integer stock) {}
    @GetMapping public List<Map<String,Object>> list(@RequestParam(defaultValue = "false") boolean demo, Principal principal){
        return products.findAllByOwnerAndDemoDataOrderByIdDesc(owner(principal),demo).stream().map(this::view).toList();
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> create(@Valid @RequestBody ProductRequest r, Principal principal){
        UserEntity owner=owner(principal); String sku=cleanSku(r.sku());
        if(sku!=null && products.existsByOwnerAndSkuIgnoreCase(owner,sku)) throw new ResponseStatusException(HttpStatus.CONFLICT,"SKU already exists");
        return view(products.save(new ProductEntity(r.name().trim(),sku,categoryName(owner,r.category()),r.price(),r.stock(),owner,false)));
    }
    @PutMapping("/{id}") public Map<String,Object> update(@PathVariable Long id,@Valid @RequestBody ProductRequest r,Principal principal){
        UserEntity owner=owner(principal);
        ProductEntity p=products.findAllByOwnerAndDemoDataOrderByIdDesc(owner,false).stream().filter(x->x.getId().equals(id)).findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Product not found"));
        String sku=cleanSku(r.sku()); if(sku!=null && products.existsByOwnerAndSkuIgnoreCaseAndIdNot(owner,sku,id)) throw new ResponseStatusException(HttpStatus.CONFLICT,"SKU already exists");
        p.update(r.name().trim(),sku,categoryName(owner,r.category()),r.price(),r.stock()); return view(products.save(p));
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id,Principal principal){
        UserEntity owner=owner(principal);
        ProductEntity product=products.findAllByOwnerAndDemoDataOrderByIdDesc(owner,false).stream().filter(x->x.getId().equals(id)).findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Product not found"));
        products.delete(product);
    }
    private UserEntity owner(Principal principal){return users.findByEmail(principal.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Account no longer exists"));}
    private String cleanSku(String sku){return sku==null||sku.isBlank()?null:sku.trim();}
    private String categoryName(UserEntity owner,String name){
        return categories.findByOwnerAndNameIgnoreCase(owner,name.trim()).map(CategoryEntity::getName)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Select a category belonging to this account"));
    }
    private Map<String,Object> view(ProductEntity p){Map<String,Object> m=new LinkedHashMap<>();m.put("id",p.getId());m.put("name",p.getName());m.put("sku",p.getSku());m.put("category",p.getCategory());m.put("price",p.getPrice());m.put("stock",p.getStock());m.put("createdAt",p.getCreatedAt().toString());m.put("demoData",p.isDemoData());return m;}
}
