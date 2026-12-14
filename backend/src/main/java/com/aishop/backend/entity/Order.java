package com.aishop.backend.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "orders", schema = "dbo")
@Getter
@Setter
@NoArgsConstructor
public class Order {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false)
  private User user;

  @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
  private BigDecimal totalAmount;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private OrderStatus status;

  @Enumerated(EnumType.STRING)
  @Column(name = "payment_status", nullable = false, length = 20)
  private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

  @Column(name = "stripe_session_id", length = 255)
  private String stripeSessionId;

  @Column(name = "payment_amount_minor")
  private Long paymentAmountMinor;

  @Column(name = "payment_currency", length = 3)
  private String paymentCurrency;

  @Column(name = "paid_at")
  private LocalDateTime paidAt;

  @Column(name = "payment_attempt", nullable = false)
  private int paymentAttempt;

  @Enumerated(EnumType.STRING)
  @Column(name = "refund_status", nullable = false, length = 20)
  private RefundStatus refundStatus = RefundStatus.NONE;

  @Column(name = "stripe_refund_id", length = 255)
  private String stripeRefundId;

  @Embedded private ShippingAddress shipping;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private LocalDateTime createdAt;
}
