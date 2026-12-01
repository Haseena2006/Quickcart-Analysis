package com.quickcart;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "categories")
public class CategoryEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 255)
    private String name;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private UserEntity owner;
    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    protected CategoryEntity() {}

    public CategoryEntity(String name, UserEntity owner) {
        this.name = name;
        this.owner = owner;
    }

    public void rename(String name) {
        this.name = name;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
}
