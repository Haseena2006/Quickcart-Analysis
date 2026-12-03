package com.quickcart;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<CategoryEntity, Long> {
    List<CategoryEntity> findAllByOwnerOrderByNameAsc(UserEntity owner);
    Optional<CategoryEntity> findByIdAndOwner(Long id, UserEntity owner);
    Optional<CategoryEntity> findByOwnerAndNameIgnoreCase(UserEntity owner, String name);
    boolean existsByOwnerAndNameIgnoreCase(UserEntity owner, String name);
    boolean existsByOwnerAndNameIgnoreCaseAndIdNot(UserEntity owner, String name, Long id);
    long countByOwner(UserEntity owner);
}
