package com.quickcart;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<CustomerEntity, Long> {
    List<CustomerEntity> findAllByOwnerOrderByNameAsc(UserEntity owner);
    Optional<CustomerEntity> findByIdAndOwner(Long id, UserEntity owner);
    Optional<CustomerEntity> findByOwnerAndNameIgnoreCase(UserEntity owner, String name);
    boolean existsByOwnerAndNameIgnoreCase(UserEntity owner, String name);
    boolean existsByOwnerAndNameIgnoreCaseAndIdNot(UserEntity owner, String name, Long id);
}
