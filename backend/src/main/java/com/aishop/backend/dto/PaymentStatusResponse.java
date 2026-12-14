package com.aishop.backend.dto;

import com.aishop.backend.entity.PaymentStatus;

public record PaymentStatusResponse(
    Long orderId, PaymentStatus paymentStatus, String checkoutStatus) {}
