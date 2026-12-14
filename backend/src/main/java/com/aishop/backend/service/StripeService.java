package com.aishop.backend.service;

import com.aishop.backend.dto.CheckoutSessionResponse;
import com.aishop.backend.dto.PaymentStatusResponse;
import com.aishop.backend.entity.Order;
import com.aishop.backend.entity.OrderStatus;
import com.aishop.backend.entity.PaymentStatus;
import com.aishop.backend.entity.RefundStatus;
import com.aishop.backend.exception.BadRequestException;
import com.aishop.backend.exception.ConflictException;
import com.aishop.backend.exception.NotFoundException;
import com.aishop.backend.exception.ServiceUnavailableException;
import com.aishop.backend.repository.OrderRepository;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.Refund;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Service
public class StripeService {
  private static final String CURRENCY = "bam";
  private static final String ORDER_NOT_FOUND = "Order not found.";

  private final OrderRepository orders;
  private final StripeGateway gateway;
  private final String frontendUrl;
  private final OrderCancellationService cancellation;
  private final boolean mockMode;

  public StripeService(
      OrderRepository orders,
      StripeGateway gateway,
      OrderCancellationService cancellation,
      @Value("${app.frontend.url:http://localhost:5173}") String frontendUrl,
      @Value("${stripe.api.key:}") String apiKey) {
    this.mockMode = apiKey.isBlank();
    this.orders = orders;
    this.gateway = gateway;
    this.cancellation = cancellation;
    this.frontendUrl = frontendUrl;
  }

  @Transactional
  public CheckoutSessionResponse createCheckoutSession(Long userId, Long orderId)
      throws StripeException {
    if (mockMode) {
      throw new ServiceUnavailableException(
          "Payments are in mock mode because Stripe is not configured.");
    }
    Order order = owned(userId, orderId);
    if (order.getPaymentStatus() != PaymentStatus.UNPAID
        || order.getStatus() == OrderStatus.CANCELLED) {
      throw new ConflictException("The order is already paid or cancelled.");
    }
    if (order.getStripeSessionId() != null) {
      Session existing = gateway.retrieve(order.getStripeSessionId());
      confirm(order, existing);
      if (!"expired".equals(existing.getStatus())) {
        return new CheckoutSessionResponse(existing.getUrl(), existing.getId());
      }
      order.setPaymentAttempt(order.getPaymentAttempt() + 1);
    }
    long minor = order.getTotalAmount().movePointRight(2).longValueExact();
    if (minor <= 0) {
      throw new BadRequestException("The order amount is invalid.");
    }
    var price =
        SessionCreateParams.LineItem.PriceData.builder()
            .setCurrency(CURRENCY)
            .setUnitAmount(minor)
            .setProductData(
                SessionCreateParams.LineItem.PriceData.ProductData.builder()
                    .setName("AIShop narudžba #" + orderId)
                    .build())
            .build();
    var params =
        SessionCreateParams.builder()
            .setMode(SessionCreateParams.Mode.PAYMENT)
            .setSuccessUrl(frontendUrl + "/checkout/success?sessionId={CHECKOUT_SESSION_ID}")
            .setCancelUrl(frontendUrl + "/checkout/cancel?orderId=" + orderId)
            .setClientReferenceId("order-" + orderId)
            .putMetadata("orderId", orderId.toString())
            .addLineItem(
                SessionCreateParams.LineItem.builder().setPriceData(price).setQuantity(1L).build())
            .build();
    Session session =
        gateway.create(params, "aishop-order-bam-v2-" + orderId + "-" + order.getPaymentAttempt());
    order.setStripeSessionId(session.getId());
    order.setPaymentAmountMinor(minor);
    order.setPaymentCurrency(CURRENCY);
    orders.saveAndFlush(order);
    log.info(
        "Created Stripe checkout session for order {} (attempt {})",
        orderId,
        order.getPaymentAttempt());
    return new CheckoutSessionResponse(session.getUrl(), session.getId());
  }

  @Transactional
  public PaymentStatusResponse sessionStatus(Long userId, String sessionId) throws StripeException {
    Order order =
        orders
            .findByStripeSessionId(sessionId)
            .orElseThrow(() -> new NotFoundException("Payment not found."));
    order = owned(userId, order.getId());
    Session session = gateway.retrieve(sessionId);
    confirm(order, session);
    return new PaymentStatusResponse(order.getId(), order.getPaymentStatus(), session.getStatus());
  }

  @Transactional
  public void handleEvent(Event event) throws StripeException {
    String type = event.getType();
    if ("refund.created".equals(type)
        || "refund.updated".equals(type)
        || "refund.failed".equals(type)) {
      String refundId = objectId(event);
      Order found = orders.findByStripeRefundId(refundId).orElse(null);
      if (found != null) {
        log.info("Processing Stripe event {} for order {}", type, found.getId());
        syncRefund(
            orders.findForPayment(found.getId()).orElseThrow(), gateway.retrieveRefund(refundId));
      }
      return;
    }
    if (!"checkout.session.completed".equals(type)
        && !"checkout.session.async_payment_succeeded".equals(type)) {
      return;
    }

    String sessionId = objectId(event);
    Order found = orders.findByStripeSessionId(sessionId).orElse(null);
    if (found == null) {
      return;
    }
    log.info("Processing Stripe event {} for order {}", type, found.getId());
    Order order = orders.findForPayment(found.getId()).orElseThrow();
    confirm(order, gateway.retrieve(sessionId));
  }

  @Transactional
  public PaymentStatusResponse cancelOrder(Long userId, Long orderId, boolean admin)
      throws StripeException {
    Order order =
        admin
            ? orders
                .findForPayment(orderId)
                .orElseThrow(() -> new NotFoundException(ORDER_NOT_FOUND))
            : owned(userId, orderId);
    if (order.getStatus() == OrderStatus.CANCELLED) {
      return result(order);
    }
    requireUnsent(order);
    if (order.getStripeSessionId() != null) {
      Session session = gateway.retrieve(order.getStripeSessionId());
      confirm(order, session);
      if (order.getPaymentStatus() != PaymentStatus.UNPAID) {
        return result(order);
      }
      if ("open".equals(session.getStatus())) {

        session = gateway.expire(session.getId());
        confirm(order, session);
      }
      if (!"expired".equals(session.getStatus())) {
        throw new ConflictException("The payment is still being processed. Please check again.");
      }
    }
    if (order.getPaymentStatus() != PaymentStatus.UNPAID) {
      throw new ConflictException("A paid order requires a refund.");
    }
    cancellation.restoreAndCancel(order);
    orders.saveAndFlush(order);
    log.info("Order {} cancelled (admin={})", orderId, admin);
    return result(order);
  }

  @Transactional
  public PaymentStatusResponse refundOrder(Long orderId) throws StripeException {
    Order order =
        orders.findForPayment(orderId).orElseThrow(() -> new NotFoundException(ORDER_NOT_FOUND));
    if (order.getPaymentStatus() == PaymentStatus.REFUNDED) {
      return result(order);
    }
    requireUnsent(order);
    if (order.getStripeRefundId() != null) {
      syncRefund(order, gateway.retrieveRefund(order.getStripeRefundId()));
      return result(order);
    }
    if (order.getStripeSessionId() == null) {
      throw new ConflictException("There is no Stripe payment for this order.");
    }
    Session session = gateway.retrieve(order.getStripeSessionId());
    confirm(order, session);
    if (order.getPaymentStatus() != PaymentStatus.PAID || session.getPaymentIntent() == null) {
      throw new ConflictException("The payment has not been confirmed yet.");
    }
    var refund =
        gateway.refund(
            session.getPaymentIntent(),
            order.getPaymentAmountMinor(),
            "aishop-refund-v1-" + orderId);
    order.setStripeRefundId(refund.getId());
    log.info("Created Stripe refund for order {}", orderId);
    syncRefund(order, refund);
    return result(order);
  }

  private void syncRefund(Order order, Refund refund) throws StripeException {
    Session session = gateway.retrieve(order.getStripeSessionId());
    if (!Objects.equals(refund.getId(), order.getStripeRefundId())
        || !Objects.equals(refund.getPaymentIntent(), session.getPaymentIntent())
        || !Objects.equals(refund.getAmount(), order.getPaymentAmountMinor())
        || !CURRENCY.equals(refund.getCurrency())) {
      log.warn("Stripe refund does not match order {}", order.getId());
      throw new ConflictException("The refund does not match this order.");
    }
    if (order.getRefundStatus() == RefundStatus.SUCCEEDED) {
      return;
    }
    switch (refund.getStatus()) {
      case "succeeded" -> {
        order.setRefundStatus(RefundStatus.SUCCEEDED);
        order.setPaymentStatus(PaymentStatus.REFUNDED);
        cancellation.restoreAndCancel(order);
      }
      case "failed", "canceled" -> order.setRefundStatus(RefundStatus.FAILED);
      default -> order.setRefundStatus(RefundStatus.PENDING);
    }
    orders.saveAndFlush(order);
    log.info("Order {} refund status is now {}", order.getId(), order.getRefundStatus());
  }

  private void requireUnsent(Order order) {
    if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.CONFIRMED) {
      throw new ConflictException("Returns of shipped goods must be processed separately first.");
    }
  }

  private PaymentStatusResponse result(Order order) {
    return new PaymentStatusResponse(
        order.getId(), order.getPaymentStatus(), order.getStatus().name());
  }

  private Order owned(Long userId, Long orderId) {
    Order order =
        orders.findForPayment(orderId).orElseThrow(() -> new NotFoundException(ORDER_NOT_FOUND));
    if (!order.getUser().getId().equals(userId)) {
      throw new NotFoundException(ORDER_NOT_FOUND);
    }
    return order;
  }

  private static String objectId(Event event) {
    return new ObjectMapper()
        .readTree(event.getDataObjectDeserializer().getRawJson())
        .path("id")
        .asText();
  }

  private void confirm(Order order, Session session) {
    if (!session.getId().equals(order.getStripeSessionId())
        || !CURRENCY.equals(session.getCurrency())
        || !Objects.equals(session.getAmountTotal(), order.getPaymentAmountMinor())
        || session.getMetadata() == null
        || !order.getId().toString().equals(session.getMetadata().get("orderId"))) {
      log.warn("Stripe checkout session does not match order {}", order.getId());
      throw new ConflictException("The payment data does not match the order.");
    }
    if ("paid".equals(session.getPaymentStatus())) {
      boolean changed = false;
      if (order.getPaymentStatus() == PaymentStatus.UNPAID) {
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPaidAt(LocalDateTime.now(ZoneOffset.UTC));
        changed = true;
      }
      if (order.getPaymentStatus() == PaymentStatus.PAID
          && order.getStatus() == OrderStatus.PENDING) {
        order.setStatus(OrderStatus.CONFIRMED);
        changed = true;
      }
      if (changed) {
        orders.saveAndFlush(order);
        log.info("Order {} marked as paid and confirmed", order.getId());
      }
    }
  }
}
