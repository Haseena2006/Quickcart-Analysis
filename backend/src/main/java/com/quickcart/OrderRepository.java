package com.quickcart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
public interface OrderRepository extends JpaRepository<OrderEntity,Long>{
 List<OrderEntity> findAllByOwnerAndDemoDataOrderByCreatedAtDesc(UserEntity owner,Boolean demoData);
 List<OrderEntity> findAllByOwnerAndCustomerAndDemoDataOrderByCreatedAtDesc(
         UserEntity owner, CustomerEntity customer, Boolean demoData);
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
