package com.aishop.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "ai_cart_proposals", schema = "dbo")
@Getter
@Setter
@NoArgsConstructor
public class CartProposal {

  public enum Type {
    ADD,
    REMOVE,
    UPDATE
  }

  public enum Status {
    PENDING,
    CONFIRMED,
    FAILED,
    REVOKED,
    EXPIRED
  }

  @Id
  @Column(name = "action_id", nullable = false, length = 36)
  private String actionId;

  @Column(name = "user_id", nullable = false)
  private Long userId;

  @Column(name = "request_id", length = 64)
  private String requestId;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false, length = 10)
  private Type type;

  @Column(name = "product_id")
  private Long productId;

  @Column(name = "item_id")
  private Long itemId;

  @Column(name = "quantity")
  private Integer quantity;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 12)
  private Status status;

  @Column(name = "expires_at", nullable = false)
  private LocalDateTime expiresAt;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "decided_at")
  private LocalDateTime decidedAt;

  @Column(name = "outcome", length = 500)
  private String outcome;
}
