package com.aishop.backend.repository;

import com.aishop.backend.entity.OrderItem;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

  @EntityGraph(attributePaths = "product")
  List<OrderItem> findByOrderId(Long orderId);

  @Query(
      """
      SELECT i FROM OrderItem i
      JOIN FETCH i.product
      WHERE i.order.id IN :orderIds
      ORDER BY i.order.id, i.id
      """)
  List<OrderItem> findByOrderIdIn(@Param("orderIds") Collection<Long> orderIds);
}
