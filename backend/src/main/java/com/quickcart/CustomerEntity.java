package com.quickcart;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "customers",
       uniqueConstraints = @UniqueConstraint(name = "ux_customers_owner_name_demo",
               columnNames = {"owner_id", "name", "demo_data"}))
public class CustomerEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 254)
    private String email;

    @Column(length = 500)
    private String address;

    @Column(name = "demo_data", nullable = false)
    private boolean demoData;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private UserEntity owner;

    protected CustomerEntity() {}

    public CustomerEntity(String name, String email, String address, UserEntity owner) {
        this(name, email, address, owner, false);
    }

    public CustomerEntity(String name, String email, String address, UserEntity owner, boolean demoData) {
        this.name = name;
        this.email = blankToNull(email);
        this.address = blankToNull(address);
        this.owner = owner;
        this.demoData = demoData;
    }

    public void update(String name, String email, String address) {
        this.name = name;
        this.email = blankToNull(email);
        this.address = blankToNull(address);
    }

    private static String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getAddress() { return address; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public boolean isDemoData() { return demoData; }
}
