package com.quickcart;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Entity @Table(name="orders")
public class OrderEntity {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false) private String customerName;
 @Column(nullable=false) private String category;
 @Column(nullable=false,precision=12,scale=2) private BigDecimal amount;
 @Column(nullable=false) private LocalDateTime createdAt=LocalDateTime.now();
 @Column(nullable=false) private String status="COMPLETED";
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="owner_id") private UserEntity owner;
 @Column(name="demo_data") private Boolean demoData=false;
 protected OrderEntity(){}
 public OrderEntity(String n,String c,BigDecimal a,UserEntity owner,boolean demoData){customerName=n;category=c;amount=a;this.owner=owner;this.demoData=demoData;}
 public Long getId(){return id;} public String getCustomerName(){return customerName;} public String getCategory(){return category;} public BigDecimal getAmount(){return amount;} public LocalDateTime getCreatedAt(){return createdAt;} public String getStatus(){return status;} public boolean isDemoData(){return Boolean.TRUE.equals(demoData);}
}
