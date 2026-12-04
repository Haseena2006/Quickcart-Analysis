package com.quickcart;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "customers")
public class CustomerEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 254)
    private String email;

    @Column(length = 500)
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_provenance", nullable = false, length = 7)
    private CustomerProvenance provenance;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private UserEntity owner;

    protected CustomerEntity() {}

    public CustomerEntity(String name, String email, String address, UserEntity owner) {
        this(name, email, address, owner, CustomerProvenance.REAL);
    }

    public CustomerEntity(String name, String email, String address, UserEntity owner,
                          CustomerProvenance provenance) {
        this.name = name;
        this.email = blankToNull(email);
        this.address = blankToNull(address);
        this.owner = owner;
        this.provenance = provenance;
    }

    public void update(String name, String email, String address) {
        this.name = name;
        this.email = blankToNull(email);
        this.address = blankToNull(address);
    }

    public void confirmAsReal() {
        if (provenance != CustomerProvenance.UNKNOWN) {
            throw new IllegalStateException("Only unknown customer profiles can be confirmed as real");
        }
        provenance = CustomerProvenance.REAL;
    }

    private static String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getAddress() { return address; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public CustomerProvenance getProvenance() { return provenance; }
}
