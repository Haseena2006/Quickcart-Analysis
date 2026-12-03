package com.quickcart;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<CustomerEntity, Long> {
    List<CustomerEntity> findAllByOwnerAndDemoDataOrderByNameAsc(UserEntity owner, boolean demoData);
    long countByOwnerAndDemoData(UserEntity owner, boolean demoData);
    Optional<CustomerEntity> findByIdAndOwner(Long id, UserEntity owner);
    Optional<CustomerEntity> findByOwnerAndNameIgnoreCaseAndDemoData(UserEntity owner, String name, boolean demoData);
    boolean existsByOwnerAndNameIgnoreCaseAndDemoData(UserEntity owner, String name, boolean demoData);
    boolean existsByOwnerAndNameIgnoreCaseAndDemoDataAndIdNot(
            UserEntity owner, String name, boolean demoData, Long id);

    @Modifying
    @Query(value = """
            DELETE FROM customers c
            WHERE c.owner_id = :ownerId
              AND c.demo_data = TRUE
              AND NOT EXISTS (
                  SELECT 1 FROM orders o
                  WHERE o.customer_id = c.id
                    AND o.demo_data = FALSE
              )
            """, nativeQuery = true)
    int deleteDemoProfilesWithoutRealOrders(@Param("ownerId") Long ownerId);
}
