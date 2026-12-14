package com.aishop.backend.dto;

import com.aishop.backend.entity.OrderStatus;
import java.math.BigDecimal;

public record OrderSummaryResponse(Long orderId, OrderStatus status, BigDecimal totalAmount) {}
