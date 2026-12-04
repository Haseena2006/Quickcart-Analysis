package com.quickcart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
public interface OrderRepository extends JpaRepository<OrderEntity,Long>{
 List<OrderEntity> findAllByOwnerAndDemoDataOrderByCreatedAtDesc(UserEntity owner,Boolean demoData);
 List<OrderEntity> findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
         UserEntity owner, CustomerEntity customer, Boolean demoData);
 @Query("""
         select new com.quickcart.CustomerOrderSummary(
             o.customer.id,
             count(o),
             sum(case when upper(o.status) not in ('CANCELLED', 'REFUNDED') then o.amount else null end),
             max(o.createdAt))
         from OrderEntity o
         where o.owner = :owner
           and o.demoData = :demoData
           and o.customer.owner = :owner
           and o.customer.id in :customerIds
         group by o.customer.id
         """)
 List<CustomerOrderSummary> summarizeByOwnerAndDemoDataAndCustomerIds(
         @Param("owner") UserEntity owner,
         @Param("demoData") Boolean demoData,
         @Param("customerIds") List<Long> customerIds);
 long countByOwnerAndCustomer(UserEntity owner, CustomerEntity customer);
 Optional<OrderEntity> findByIdAndOwnerAndDemoData(Long id,UserEntity owner,Boolean demoData);
 @Query("select count(o) from OrderEntity o where o.owner = :owner and lower(trim(o.category)) = lower(:category)")
 long countByOwnerAndCategoryIgnoreCase(UserEntity owner, String category);
 long countByOwnerAndDemoData(UserEntity owner,Boolean demoData);
 void deleteAllByOwnerAndDemoData(UserEntity owner,Boolean demoData);

 @Modifying
 @Query("update OrderEntity o set o.category = :newName where o.owner = :owner and lower(trim(o.category)) = lower(:oldName)")
 int renameCategory(UserEntity owner, String oldName, String newName);
}
