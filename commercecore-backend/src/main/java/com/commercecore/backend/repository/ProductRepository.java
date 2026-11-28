package com.commercecore.backend.repository;

import com.commercecore.backend.entity.Product;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    Optional<Product> findBySlug(String slug);
    Optional<Product> findBySku(String sku);
    boolean existsBySkuIgnoreCase(String sku);
    long countByCategoryId(Long categoryId);

    /** Atomically reserves stock only if enough units remain. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Product p SET p.stockQuantity = p.stockQuantity - :quantity, "
            + "p.unitsSold = COALESCE(p.unitsSold, 0) + :quantity "
            + "WHERE p.id = :productId AND p.stockQuantity >= :quantity")
    int reserveStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    /** Atomically restores stock after a valid order cancellation. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Product p SET p.stockQuantity = p.stockQuantity + :quantity, "
            + "p.unitsSold = CASE WHEN COALESCE(p.unitsSold, 0) >= :quantity "
            + "THEN COALESCE(p.unitsSold, 0) - :quantity ELSE 0 END WHERE p.id = :productId")
    int restoreStock(@Param("productId") Long productId, @Param("quantity") int quantity);
    java.util.List<Product> findTop10ByActiveTrueOrderByCreatedAtDesc();
    java.util.List<Product> findTop10ByActiveTrueOrderByUnitsSoldDesc();
    java.util.List<Product> findTop10ByActiveTrueAndFeaturedTrueOrderByCreatedAtDesc();
}
