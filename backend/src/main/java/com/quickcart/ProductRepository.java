package com.quickcart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
public interface ProductRepository extends JpaRepository<ProductEntity, Long> {
    boolean existsByOwnerAndSkuIgnoreCase(UserEntity owner, String sku);
    boolean existsByOwnerAndSkuIgnoreCaseAndIdNot(UserEntity owner, String sku, Long id);
    List<ProductEntity> findAllByOwnerAndDemoDataOrderByIdDesc(UserEntity owner, Boolean demoData);
    @Query("select count(p) from ProductEntity p where p.owner = :owner and lower(trim(p.category)) = lower(:category)")
    long countByOwnerAndCategoryIgnoreCase(UserEntity owner, String category);
    long countByOwnerAndDemoData(UserEntity owner, Boolean demoData);
    void deleteAllByOwnerAndDemoData(UserEntity owner, Boolean demoData);

    @Modifying
    @Query("update ProductEntity p set p.category = :newName where p.owner = :owner and lower(trim(p.category)) = lower(:oldName)")
    int renameCategory(UserEntity owner, String oldName, String newName);
}
