package com.quickcart;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "products", uniqueConstraints = @UniqueConstraint(columnNames = {"owner_id", "sku"}))
public class ProductEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 120) private String name;
    @Column(length = 60) private String sku;
    @Column(nullable = false, length = 80) private String category;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal price;
    @Column(nullable = false) private Integer stock;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "owner_id") private UserEntity owner;
    @Column(name = "demo_data") private Boolean demoData = false;
    protected ProductEntity() {}
    public ProductEntity(String name, String sku, String category, BigDecimal price, Integer stock, UserEntity owner, boolean demoData) {
        this.name=name; this.sku=(sku==null || sku.isBlank())?null:sku.trim(); this.category=category; this.price=price; this.stock=stock; this.owner=owner; this.demoData=demoData;
    }
    public void update(String name, String sku, String category, BigDecimal price, Integer stock) {
        this.name=name; this.sku=(sku==null || sku.isBlank())?null:sku.trim(); this.category=category; this.price=price; this.stock=stock;
    }
    public Long getId(){return id;} public String getName(){return name;} public String getSku(){return sku;}
    public String getCategory(){return category;} public BigDecimal getPrice(){return price;} public Integer getStock(){return stock;}
    public LocalDateTime getCreatedAt(){return createdAt;}
    public boolean isDemoData(){return Boolean.TRUE.equals(demoData);}
}
