package com.aishop.backend.service;

import com.aishop.backend.entity.Order;
import com.aishop.backend.entity.OrderStatus;
import com.aishop.backend.exception.ConflictException;
import com.aishop.backend.repository.OrderItemRepository;
import com.aishop.backend.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class OrderCancellationService {
  private final OrderItemRepository items;
  private final ProductRepository products;

  public OrderCancellationService(OrderItemRepository items, ProductRepository products) {
    this.items = items;
    this.products = products;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void restoreAndCancel(Order order) {
    if (order.getStatus() == OrderStatus.CANCELLED) return;
    if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.CONFIRMED)
      throw new ConflictException("Shipped goods require return processing first.");
    for (var item : items.findByOrderId(order.getId())) {
      if (products.increaseStock(item.getProduct().getId(), item.getQuantity()) != 1)
        throw new ConflictException("Stock was not updated; please try again.");
    }
    order.setStatus(OrderStatus.CANCELLED);
    log.info("Order {} cancelled and stock restored", order.getId());
  }
}
