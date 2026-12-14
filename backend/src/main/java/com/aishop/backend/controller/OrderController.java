package com.aishop.backend.controller;

import com.aishop.backend.dto.OrderResponse;
import com.aishop.backend.dto.ShippingDetails;
import com.aishop.backend.dto.UpdateOrderStatusRequest;
import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.OrderService;
import com.aishop.backend.web.PaginationHeaders;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Orders")
@RestController
@RequestMapping("/api/orders")
public class OrderController {

  static final int DEFAULT_PAGE_SIZE = 100;

  private final OrderService orderService;

  public OrderController(OrderService orderService) {
    this.orderService = orderService;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public OrderResponse createOrder(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ShippingDetails shipping) {
    return orderService.createOrder(CurrentUser.id(jwt), shipping);
  }

  @GetMapping("/my")
  public List<OrderResponse> getMyOrders(@AuthenticationPrincipal Jwt jwt) {
    return orderService.getMyOrders(CurrentUser.id(jwt));
  }

  @GetMapping("/my/{orderId}")
  public OrderResponse getMyOrder(@AuthenticationPrincipal Jwt jwt, @PathVariable Long orderId) {
    return orderService.getMyOrder(CurrentUser.id(jwt), orderId);
  }

  @GetMapping
  public ResponseEntity<List<OrderResponse>> getAllOrders(
      @ParameterObject
          @PageableDefault(
              size = DEFAULT_PAGE_SIZE,
              sort = "createdAt",
              direction = Sort.Direction.DESC)
          Pageable pageable) {
    return PaginationHeaders.ok(orderService.getAllOrders(pageable));
  }

  @PutMapping("/{orderId}/status")
  public OrderResponse updateOrderStatus(
      @PathVariable Long orderId, @Valid @RequestBody UpdateOrderStatusRequest request) {
    return orderService.updateOrderStatus(orderId, request);
  }
}
