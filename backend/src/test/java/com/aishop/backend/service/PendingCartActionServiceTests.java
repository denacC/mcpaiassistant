package com.aishop.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aishop.backend.dto.AddCartItemRequest;
import com.aishop.backend.dto.ShoppingCartResponse;
import com.aishop.backend.dto.UpdateCartItemRequest;
import com.aishop.backend.entity.CartProposal.Status;
import com.aishop.backend.exception.ApiException;
import com.aishop.backend.exception.BadRequestException;
import com.aishop.backend.repository.CartProposalRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest(showSql = false)
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PendingCartActionServiceTests {

  @Autowired CartProposalRepository proposals;
  @Autowired PlatformTransactionManager transactionManager;

  private final ShoppingCartService cart = mock(ShoppingCartService.class);
  private final ShoppingCartResponse result =
      new ShoppingCartResponse(1L, List.of(), BigDecimal.ZERO, 0);
  private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
  private PendingCartActionService service;

  @BeforeEach
  void setUp() {
    proposals.deleteAll();
    service = newInstance();
  }

  private PendingCartActionService newInstance() {
    return new PendingCartActionService(proposals, cart, transactionManager, clock);
  }

  @Test
  void proposalsDoNotMutateCartAndAreScopedToUserAndRequest() {
    var action =
        service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 2, "request-a");
    assertEquals(List.of(action), service.forRequest(7L, "request-a"));
    assertTrue(service.forRequest(8L, "request-a").isEmpty());
    assertTrue(service.forRequest(7L, "request-b").isEmpty());
    verifyNoInteractions(cart);
    assertThrows(ApiException.class, () -> service.confirm(8L, action.actionId()));
    verifyNoInteractions(cart);
    assertTrue(service.isPending(7L, action.actionId()));
  }

  @Test
  void proposalSurvivesRestartAndCanBeConfirmedByANewInstance() {
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 2, "r");
    when(cart.addItem(7L, new AddCartItemRequest(40L, 2))).thenReturn(result);

    var afterRestart = newInstance();
    assertTrue(afterRestart.isPending(7L, action.actionId()));
    assertEquals(List.of(action), afterRestart.forRequest(7L, "r"));
    assertEquals(
        PendingCartActionService.CONFIRMED_MESSAGE,
        afterRestart.confirm(7L, action.actionId()).message());
    verify(cart, times(1)).addItem(7L, new AddCartItemRequest(40L, 2));
  }

  @Test
  void concurrentConfirmationExecutesAtMostOnce() throws Exception {
    when(cart.addItem(eq(7L), any(AddCartItemRequest.class))).thenReturn(result);
    when(cart.getCart(7L)).thenReturn(result);
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 2);
    var start = new CountDownLatch(1);
    var successes = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(8)) {
      var tasks =
          IntStream.range(0, 8)
              .mapToObj(i ->
                  executor.submit(() -> {
                    start.await();
                    service.confirm(7L, action.actionId());
                    successes.incrementAndGet();
                    return null;
                  }))
              .toList();
      start.countDown();
      for (var task : tasks) task.get();
    }
    assertEquals(8, successes.get());
    verify(cart, times(1)).addItem(7L, new AddCartItemRequest(40L, 2));
    assertEquals(Status.CONFIRMED, proposals.findById(action.actionId()).orElseThrow().getStatus());
  }

  @Test
  void repeatedConfirmationReplaysRecordedOutcomeWithoutSecondMutation() {
    var current = new ShoppingCartResponse(1L, List.of(), BigDecimal.TEN, 3);
    when(cart.updateItem(eq(7L), eq(91L), any(UpdateCartItemRequest.class))).thenReturn(result);
    when(cart.getCart(7L)).thenReturn(current);
    var action =
        service.create(
            7L, PendingCartActionService.ActionType.UPDATE, null, 91L, 3, "clarification");
    verifyNoInteractions(cart);
    assertThrows(ApiException.class, () -> service.confirm(8L, action.actionId()));
    verifyNoInteractions(cart);

    var first = service.confirm(7L, action.actionId());
    var second = service.confirm(7L, action.actionId());

    assertEquals(first.message(), second.message());
    assertEquals(current, second.cart());
    verify(cart, times(1)).updateItem(7L, 91L, new UpdateCartItemRequest(3));
    var stored = proposals.findById(action.actionId()).orElseThrow();
    assertEquals(Status.CONFIRMED, stored.getStatus());
    assertEquals(PendingCartActionService.CONFIRMED_MESSAGE, stored.getOutcome());
    assertNotNull(stored.getDecidedAt());
    assertFalse(service.isPending(7L, action.actionId()));
  }

  @Test
  void updateAndRemoveUseCartItemIdsRatherThanProductIds() {
    when(cart.updateItem(eq(7L), eq(91L), any(UpdateCartItemRequest.class))).thenReturn(result);
    when(cart.removeItem(7L, 91L)).thenReturn(result);
    var update = service.create(7L, PendingCartActionService.ActionType.UPDATE, null, 91L, 3);
    service.confirm(7L, update.actionId());
    verify(cart).updateItem(7L, 91L, new UpdateCartItemRequest(3));
    var remove = service.create(7L, PendingCartActionService.ActionType.REMOVE, null, 91L, null);
    service.confirm(7L, remove.actionId());
    verify(cart).removeItem(7L, 91L);
  }

  @Test
  void failedCartMutationIsRecordedAndNotRetried() {
    when(cart.addItem(anyLong(), any())).thenThrow(new BadRequestException("Nema dovoljno zaliha"));
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 2);

    assertThrows(BadRequestException.class, () -> service.confirm(7L, action.actionId()));
    var repeated = assertThrows(ApiException.class, () -> service.confirm(7L, action.actionId()));

    assertEquals(409, repeated.getStatusCode().value());
    verify(cart, times(1)).addItem(anyLong(), any());
    var stored = proposals.findById(action.actionId()).orElseThrow();
    assertEquals(Status.FAILED, stored.getStatus());
    assertEquals("Nema dovoljno zaliha", stored.getOutcome());
  }

  @Test
  void expiredProposalIsRecordedAsExpiredAndNeverApplied() {
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 1);
    clock.advance(PendingCartActionService.LIFETIME.plusSeconds(1));

    var expired = assertThrows(ApiException.class, () -> service.confirm(7L, action.actionId()));
    assertEquals(410, expired.getStatusCode().value());
    assertEquals(Status.EXPIRED, proposals.findById(action.actionId()).orElseThrow().getStatus());
    assertFalse(service.isPending(7L, action.actionId()));
    verifyNoInteractions(cart);
  }

  @Test
  void revokedProposalCannotBeConfirmedAndOnlyOwnerCanRevoke() {
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 1);
    service.revoke(8L, action.actionId());
    assertTrue(service.isPending(7L, action.actionId()));

    service.revoke(7L, action.actionId());

    var gone = assertThrows(ApiException.class, () -> service.confirm(7L, action.actionId()));
    assertEquals(404, gone.getStatusCode().value());
    assertEquals(Status.REVOKED, proposals.findById(action.actionId()).orElseThrow().getStatus());
    verifyNoInteractions(cart);
  }

  @Test
  void expiryIsReportedInUtc() {
    var action = service.create(7L, PendingCartActionService.ActionType.ADD, 40L, null, 1);
    assertEquals(
        clock.instant().plus(PendingCartActionService.LIFETIME),
        action.expiresAt(),
        "expiresAt must be the UTC creation time plus the proposal lifetime");
  }

  static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
