package com.aishop.backend.dto;

import com.aishop.backend.entity.OrderStatus;
import com.aishop.backend.entity.PaymentStatus;
import com.aishop.backend.entity.RefundStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
    Long id,
    Long userId,
    OrderStatus status,
    BigDecimal totalAmount,
    LocalDateTime createdAt,
    List<OrderItemResponse> items,
    PaymentStatus paymentStatus,
    RefundStatus refundStatus,
    ShippingDetails shipping) {}
