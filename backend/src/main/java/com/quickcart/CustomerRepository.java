package com.quickcart;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<CustomerEntity, Long> {
    List<CustomerEntity> findAllByOwnerAndProvenanceOrderByNameAsc(
            UserEntity owner, CustomerProvenance provenance);
    List<CustomerEntity> findAllByOwnerAndProvenanceInOrderByNameAsc(
            UserEntity owner, List<CustomerProvenance> provenance);
    long countByOwnerAndProvenance(UserEntity owner, CustomerProvenance provenance);
    Optional<CustomerEntity> findByIdAndOwner(Long id, UserEntity owner);
    @Query("""
            select c from CustomerEntity c
            where c.owner = :owner
              and lower(trim(c.name)) = lower(trim(:name))
              and c.provenance = :provenance
            """)
    Optional<CustomerEntity> findByOwnerAndNameAndProvenance(
            @Param("owner") UserEntity owner,
            @Param("name") String name,
            @Param("provenance") CustomerProvenance provenance);

    @Query("""
            select count(c) > 0 from CustomerEntity c
            where c.owner = :owner
              and lower(trim(c.name)) = lower(trim(:name))
              and c.provenance = :provenance
            """)
    boolean existsByOwnerAndNameAndProvenance(
            @Param("owner") UserEntity owner,
            @Param("name") String name,
            @Param("provenance") CustomerProvenance provenance);

    @Query("""
            select count(c) > 0 from CustomerEntity c
            where c.owner = :owner
              and lower(trim(c.name)) = lower(trim(:name))
              and c.provenance in :provenance
              and c.id <> :id
            """)
    boolean existsByOwnerAndNameAndProvenanceInAndIdNot(
            @Param("owner") UserEntity owner,
            @Param("name") String name,
            @Param("provenance") List<CustomerProvenance> provenance,
            @Param("id") Long id);

    @Modifying
    @Query(value = """
            DELETE FROM customers c
            WHERE c.owner_id = :ownerId
              AND c.customer_provenance = 'DEMO'
              AND NOT EXISTS (
                  SELECT 1 FROM orders o
                  WHERE o.customer_id = c.id
                    AND o.demo_data = FALSE
              )
            """, nativeQuery = true)
    int deleteDemoProfilesWithoutRealOrders(@Param("ownerId") Long ownerId);
}
