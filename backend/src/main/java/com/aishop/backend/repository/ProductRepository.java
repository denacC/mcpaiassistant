package com.aishop.backend.repository;

import com.aishop.backend.entity.Product;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductRepository
    extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

  List<Product> findByCategoryId(Long categoryId);

  @Override
  @EntityGraph(attributePaths = "category")
  Page<Product> findAll(Specification<Product> specification, Pageable pageable);

  @Modifying
  @Query(
      """
      UPDATE Product p
      SET p.stock = p.stock - :quantity
      WHERE p.id = :productId
        AND p.stock >= :quantity
      """)
  int decreaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);

  @Modifying
  @Query(
      """
      UPDATE Product p
      SET p.stock = p.stock + :quantity
      WHERE p.id = :productId
      """)
  int increaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);
}
