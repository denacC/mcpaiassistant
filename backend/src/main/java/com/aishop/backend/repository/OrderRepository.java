package com.aishop.backend.repository;

import com.aishop.backend.dto.OrderSummaryResponse;
import com.aishop.backend.entity.Order;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from Order o where o.id = :id")
  Optional<Order> findForPayment(@Param("id") Long id);

  Optional<Order> findByStripeRefundId(String stripeRefundId);

  Optional<Order> findByStripeSessionId(String stripeSessionId);

  @EntityGraph(attributePaths = "user")
  List<Order> findByUserIdOrderByCreatedAtDesc(Long userId);

  @Query(
      "select new com.aishop.backend.dto.OrderSummaryResponse(o.id, o.status, o.totalAmount)"
          + " from Order o where o.user.id = :userId order by o.createdAt desc, o.id desc")
  List<OrderSummaryResponse> findSummariesByUserId(@Param("userId") Long userId);

  @EntityGraph(attributePaths = "user")
  Optional<Order> findByIdAndUserId(Long orderId, Long userId);

  @Override
  @EntityGraph(attributePaths = "user")
  Page<Order> findAll(Pageable pageable);
}
