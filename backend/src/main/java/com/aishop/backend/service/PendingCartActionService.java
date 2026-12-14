package com.aishop.backend.service;

import com.aishop.backend.dto.AddCartItemRequest;
import com.aishop.backend.dto.ShoppingCartResponse;
import com.aishop.backend.dto.UpdateCartItemRequest;
import com.aishop.backend.entity.CartProposal;
import com.aishop.backend.entity.CartProposal.Status;
import com.aishop.backend.exception.BadRequestException;
import com.aishop.backend.exception.ConflictException;
import com.aishop.backend.exception.GoneException;
import com.aishop.backend.exception.NotFoundException;
import com.aishop.backend.exception.UnauthorizedException;
import com.aishop.backend.repository.CartProposalRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class PendingCartActionService {

  static final Duration LIFETIME = Duration.ofMinutes(10);
  static final String CONFIRMED_MESSAGE = "Promjena korpe je uspješno izvršena.";
  static final String FAILED_MESSAGE =
      "Ova promjena korpe nije izvršena. Zatražite novi prijedlog od asistenta.";
  private static final int OUTCOME_LIMIT = 500;

  private final CartProposalRepository proposals;
  private final ShoppingCartService cartService;
  private final TransactionTemplate transaction;
  private final TransactionTemplate separateTransaction;
  private final Clock clock;

  @Autowired
  public PendingCartActionService(
      CartProposalRepository proposals,
      ShoppingCartService cartService,
      PlatformTransactionManager transactionManager) {
    this(proposals, cartService, transactionManager, Clock.systemUTC());
  }

  PendingCartActionService(
      CartProposalRepository proposals,
      ShoppingCartService cartService,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.proposals = proposals;
    this.cartService = cartService;
    this.transaction = new TransactionTemplate(transactionManager);
    this.separateTransaction = new TransactionTemplate(transactionManager);
    this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.clock = clock;
  }

  public enum ActionType {
    ADD,
    REMOVE,
    UPDATE
  }

  public record PendingAction(
      String actionId,
      Long userId,
      ActionType type,
      Long productId,
      Long itemId,
      Integer quantity,
      Instant expiresAt,
      String requestId) {}

  public record ConfirmationResult(String message, ShoppingCartResponse cart) {}

  private sealed interface Decision {}

  private record Applied(ConfirmationResult result) implements Decision {}

  private record Expired() implements Decision {}

  private static final class CartMutationFailed extends RuntimeException {
    CartMutationFailed(RuntimeException cause) {
      super(cause);
    }

    RuntimeException original() {
      return (RuntimeException) getCause();
    }
  }

  public PendingAction create(
      Long userId, ActionType type, Long productId, Long itemId, Integer quantity) {
    return create(userId, type, productId, itemId, quantity, null);
  }

  public PendingAction create(
      Long userId,
      ActionType type,
      Long productId,
      Long itemId,
      Integer quantity,
      String requestId) {
    if (userId == null || userId <= 0) {
      throw new UnauthorizedException("Authentication required");
    }
    if (type == null) {
      throw new BadRequestException("Action type is required");
    }
    switch (type) {
      case ADD -> {
        requirePositive(productId, "productId");
        requirePositive(quantity, "quantity");
      }
      case REMOVE -> requirePositive(itemId, "itemId");
      case UPDATE -> {
        requirePositive(itemId, "itemId");
        requirePositive(quantity, "quantity");
      }
    }

    LocalDateTime now = now();
    CartProposal proposal = new CartProposal();
    proposal.setActionId(UUID.randomUUID().toString());
    proposal.setUserId(userId);
    proposal.setRequestId(requestId);
    proposal.setType(CartProposal.Type.valueOf(type.name()));
    proposal.setProductId(type == ActionType.ADD ? productId : null);
    proposal.setItemId(type == ActionType.ADD ? null : itemId);
    proposal.setQuantity(type == ActionType.REMOVE ? null : quantity);
    proposal.setStatus(Status.PENDING);
    proposal.setCreatedAt(now);
    proposal.setExpiresAt(now.plus(LIFETIME));
    proposals.save(proposal);

    log.info(
        "Pending cart action created: actionId={}, type={}, userId={}",
        proposal.getActionId(),
        type,
        userId);
    return toAction(proposal);
  }

  public List<PendingAction> forRequest(Long userId, String requestId) {
    if (userId == null || requestId == null) {
      return List.of();
    }
    return proposals.findPendingForRequest(userId, requestId, now()).stream()
        .map(PendingCartActionService::toAction)
        .toList();
  }

  public boolean isPending(Long userId, String actionId) {
    return userId != null && actionId != null && proposals.isPending(userId, actionId, now());
  }

  public void revoke(Long userId, String actionId) {
    if (userId == null || actionId == null) {
      return;
    }
    Integer revoked = transaction.execute(status -> proposals.revoke(userId, actionId, now()));
    if (revoked != null && revoked > 0) {
      log.info("Pending cart action revoked: actionId={}, userId={}", actionId, userId);
    }
  }

  public ConfirmationResult confirm(Long userId, String actionId) {
    if (userId == null || userId <= 0) {
      throw new UnauthorizedException("Authentication required");
    }
    Decision decision;
    try {
      decision = transaction.execute(status -> decide(userId, actionId));
    } catch (CartMutationFailed failure) {
      recordFailure(userId, actionId, failure.original());
      throw failure.original();
    }
    if (decision instanceof Applied applied) {
      return applied.result();
    }
    throw new GoneException("Confirmation has expired");
  }

  private Decision decide(Long userId, String actionId) {
    CartProposal proposal =
        proposals
            .findForDecision(actionId)
            .filter(found -> found.getUserId().equals(userId))
            .orElseThrow(() -> new NotFoundException("Pending action not found"));

    return switch (proposal.getStatus()) {
      case CONFIRMED -> {
        log.info("Repeated confirmation replayed: actionId={}, userId={}", actionId, userId);
        yield new Applied(
            new ConfirmationResult(proposal.getOutcome(), cartService.getCart(userId)));
      }
      case REVOKED -> throw new NotFoundException("Pending action not found");
      case FAILED -> throw new ConflictException(FAILED_MESSAGE);
      case EXPIRED -> throw new GoneException("Confirmation has expired");
      case PENDING -> {
        LocalDateTime now = now();
        if (!now.isBefore(proposal.getExpiresAt())) {
          proposal.setStatus(Status.EXPIRED);
          proposal.setDecidedAt(now);
          yield new Expired();
        }
        ShoppingCartResponse cart;
        try {
          cart = apply(userId, proposal);
        } catch (RuntimeException ex) {
          throw new CartMutationFailed(ex);
        }
        proposal.setStatus(Status.CONFIRMED);
        proposal.setDecidedAt(now);
        proposal.setOutcome(CONFIRMED_MESSAGE);
        proposals.saveAndFlush(proposal);
        log.info(
            "Cart action confirmed: actionId={}, type={}, userId={}",
            actionId,
            proposal.getType(),
            userId);
        yield new Applied(new ConfirmationResult(CONFIRMED_MESSAGE, cart));
      }
    };
  }

  private ShoppingCartResponse apply(Long userId, CartProposal proposal) {
    return switch (proposal.getType()) {
      case ADD ->
          cartService.addItem(
              userId, new AddCartItemRequest(proposal.getProductId(), proposal.getQuantity()));
      case REMOVE -> cartService.removeItem(userId, proposal.getItemId());
      case UPDATE ->
          cartService.updateItem(
              userId, proposal.getItemId(), new UpdateCartItemRequest(proposal.getQuantity()));
    };
  }

  private void recordFailure(Long userId, String actionId, RuntimeException cause) {
    try {
      separateTransaction.executeWithoutResult(status ->
          proposals
              .findForDecision(actionId)
              .filter(found -> found.getUserId().equals(userId))
              .filter(found -> found.getStatus() == Status.PENDING)
              .ifPresent(found -> {
                found.setStatus(Status.FAILED);
                found.setDecidedAt(now());
                found.setOutcome(truncate(cause.getMessage()));
              }));
      log.warn(
          "Cart action failed and will not be retried: actionId={}, userId={}, reason={}",
          actionId,
          userId,
          cause.getMessage());
    } catch (RuntimeException ex) {
      log.error("Could not record failed cart action: actionId={}", actionId, ex);
    }
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  private static PendingAction toAction(CartProposal proposal) {
    return new PendingAction(
        proposal.getActionId(),
        proposal.getUserId(),
        ActionType.valueOf(proposal.getType().name()),
        proposal.getProductId(),
        proposal.getItemId(),
        proposal.getQuantity(),
        proposal.getExpiresAt().toInstant(ZoneOffset.UTC),
        proposal.getRequestId());
  }

  private static String truncate(String text) {
    String value = text == null || text.isBlank() ? "Cart mutation failed" : text;
    return value.length() > OUTCOME_LIMIT ? value.substring(0, OUTCOME_LIMIT) : value;
  }

  private static void requirePositive(Long value, String field) {
    if (value == null || value <= 0) {
      throw new BadRequestException(field + " must be positive");
    }
  }

  private static void requirePositive(Integer value, String field) {
    if (value == null || value <= 0) {
      throw new BadRequestException(field + " must be positive");
    }
  }
}
