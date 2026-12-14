package com.aishop.backend.service;

import com.aishop.backend.dto.*;
import com.aishop.backend.entity.*;
import com.aishop.backend.exception.BadRequestException;
import com.aishop.backend.exception.ConflictException;
import com.aishop.backend.exception.NotFoundException;
import com.aishop.backend.repository.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class OrderService {

  private final OrderRepository orderRepository;
  private final OrderItemRepository orderItemRepository;
  private final ShoppingCartRepository cartRepository;
  private final CartItemRepository cartItemRepository;
  private final ProductRepository productRepository;
  private final UserRepository userRepository;
  private final EntityManager entityManager;

  public OrderService(
      OrderRepository orderRepository,
      OrderItemRepository orderItemRepository,
      ShoppingCartRepository cartRepository,
      CartItemRepository cartItemRepository,
      ProductRepository productRepository,
      UserRepository userRepository,
      EntityManager entityManager) {

    this.orderRepository = orderRepository;
    this.orderItemRepository = orderItemRepository;
    this.cartRepository = cartRepository;
    this.cartItemRepository = cartItemRepository;
    this.productRepository = productRepository;
    this.userRepository = userRepository;
    this.entityManager = entityManager;
  }

  @Transactional
  public OrderResponse createOrder(Long userId, ShippingDetails shipping) {

    User user =
        userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found"));

    ShoppingCart cart =
        cartRepository
            .findForCheckout(userId)
            .orElseThrow(() -> new BadRequestException("Shopping cart is empty"));

    List<CartItem> cartItems = cartItemRepository.findByCartId(cart.getId());

    if (cartItems.isEmpty()) {
      throw new BadRequestException("Shopping cart is empty");
    }

    Order order = new Order();
    order.setUser(user);
    order.setShipping(
        new ShippingAddress(
            shipping.firstName(),
            shipping.lastName(),
            shipping.email(),
            shipping.address(),
            shipping.city(),
            shipping.postalCode(),
            shipping.phone()));
    order.setStatus(OrderStatus.PENDING);
    order.setTotalAmount(BigDecimal.ZERO);

    order = orderRepository.saveAndFlush(order);

    BigDecimal totalAmount = BigDecimal.ZERO;

    for (CartItem cartItem : cartItems) {

      Product product = cartItem.getProduct();
      int quantity = cartItem.getQuantity();

      if (quantity <= 0) {
        throw new BadRequestException("Invalid product quantity");
      }

      int updatedRows = productRepository.decreaseStock(product.getId(), quantity);

      if (updatedRows != 1) {
        throw new BadRequestException("Insufficient stock for product: " + product.getName());
      }

      BigDecimal unitPrice = product.getPrice();

      BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));

      OrderItem orderItem = new OrderItem();
      orderItem.setOrder(order);
      orderItem.setProduct(product);
      orderItem.setProductName(product.getName());
      orderItem.setQuantity(quantity);
      orderItem.setUnitPrice(unitPrice);
      orderItem.setSubtotal(subtotal);

      orderItemRepository.save(orderItem);

      totalAmount = totalAmount.add(subtotal);
    }

    order.setTotalAmount(totalAmount);
    orderRepository.save(order);

    cartItemRepository.deleteAll(cartItems);
    cartItemRepository.flush();

    orderItemRepository.flush();

    entityManager.flush();
    entityManager.refresh(order);

    log.info(
        "Order {} created for userId={} with {} item(s), total={}",
        order.getId(),
        userId,
        cartItems.size(),
        totalAmount);

    return buildResponse(order);
  }

  @Transactional(readOnly = true)
  public List<OrderResponse> getMyOrders(Long userId) {

    return buildResponses(orderRepository.findByUserIdOrderByCreatedAtDesc(userId));
  }

  @Transactional(readOnly = true)
  public List<OrderSummaryResponse> getMyOrderSummaries(Long userId) {

    return orderRepository.findSummariesByUserId(userId);
  }

  @Transactional(readOnly = true)
  public OrderResponse getMyOrder(Long userId, Long orderId) {

    Order order =
        orderRepository
            .findByIdAndUserId(orderId, userId)
            .orElseThrow(() -> new NotFoundException("Order not found"));

    return buildResponse(order);
  }

  @Transactional(readOnly = true)
  public Page<OrderResponse> getAllOrders(Pageable pageable) {

    Page<Order> orders = orderRepository.findAll(pageable);
    return new PageImpl<>(buildResponses(orders.getContent()), pageable, orders.getTotalElements());
  }

  @Transactional
  public OrderResponse updateOrderStatus(Long orderId, UpdateOrderStatusRequest request) {

    Order order =
        orderRepository
            .findForPayment(orderId)
            .orElseThrow(() -> new NotFoundException("Order not found"));

    if (order.getRefundStatus() == RefundStatus.PENDING
        || order.getPaymentStatus() == PaymentStatus.REFUNDED) {
      throw new ConflictException("The order has a refund and cannot be processed further.");
    }
    OrderStatus currentStatus = order.getStatus();
    OrderStatus newStatus = request.status();

    if (!isValidTransition(currentStatus, newStatus)) {
      throw new BadRequestException("Invalid order status transition");
    }

    if (newStatus == OrderStatus.CANCELLED && order.getStripeSessionId() != null) {
      throw new ConflictException(
          "The order has a started payment. Close the Stripe session or process a refund first.");
    }

    List<OrderItem> items = orderItemRepository.findByOrderId(orderId);

    if (newStatus == OrderStatus.CANCELLED) {

      for (OrderItem item : items) {

        int updatedRows =
            productRepository.increaseStock(item.getProduct().getId(), item.getQuantity());

        if (updatedRows != 1) {
          throw new ConflictException("Unable to restore product stock");
        }
      }
    }

    order.setStatus(newStatus);
    orderRepository.saveAndFlush(order);
    log.info("Order {} status changed from {} to {}", orderId, currentStatus, newStatus);

    return buildResponse(order, items);
  }

  private boolean isValidTransition(OrderStatus current, OrderStatus next) {

    return switch (current) {
      case PENDING -> next == OrderStatus.CONFIRMED || next == OrderStatus.CANCELLED;

      case CONFIRMED -> next == OrderStatus.SHIPPED || next == OrderStatus.CANCELLED;

      case SHIPPED -> next == OrderStatus.DELIVERED;

      case DELIVERED, CANCELLED -> false;
    };
  }

  private OrderResponse buildResponse(Order order) {
    return buildResponse(order, orderItemRepository.findByOrderId(order.getId()));
  }

  private List<OrderResponse> buildResponses(List<Order> orders) {

    if (orders.isEmpty()) {
      return List.of();
    }

    Map<Long, List<OrderItem>> itemsByOrder =
        orderItemRepository.findByOrderIdIn(orders.stream().map(Order::getId).toList()).stream()
            .collect(Collectors.groupingBy(item -> item.getOrder().getId()));

    return orders.stream()
        .map(order -> buildResponse(order, itemsByOrder.getOrDefault(order.getId(), List.of())))
        .toList();
  }

  private OrderResponse buildResponse(Order order, List<OrderItem> orderItems) {

    List<OrderItemResponse> items = orderItems.stream().map(this::toItemResponse).toList();

    return new OrderResponse(
        order.getId(),
        order.getUser().getId(),
        order.getStatus(),
        order.getTotalAmount(),
        order.getCreatedAt(),
        items,
        order.getPaymentStatus(),
        order.getRefundStatus(),
        order.getShipping() == null
            ? null
            : new ShippingDetails(
                order.getShipping().getFirstName(),
                order.getShipping().getLastName(),
                order.getShipping().getEmail(),
                order.getShipping().getAddress(),
                order.getShipping().getCity(),
                order.getShipping().getPostalCode(),
                order.getShipping().getPhone()));
  }

  private OrderItemResponse toItemResponse(OrderItem item) {

    return new OrderItemResponse(
        item.getId(),
        item.getProduct().getId(),
        item.getProductName(),
        item.getQuantity(),
        item.getUnitPrice(),
        item.getSubtotal());
  }
}
