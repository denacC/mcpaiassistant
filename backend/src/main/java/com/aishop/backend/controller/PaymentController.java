package com.aishop.backend.controller;

import com.aishop.backend.dto.CheckoutSessionResponse;
import com.aishop.backend.dto.PaymentStatusResponse;
import com.aishop.backend.exception.BadRequestException;
import com.aishop.backend.exception.PaymentProviderException;
import com.aishop.backend.exception.ServiceUnavailableException;
import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.StripeService;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.net.Webhook;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@Tag(name = "Payments")
@RestController
@RequestMapping("/api/checkout")
public class PaymentController {
  private final StripeService stripe;
  private final String webhookSecret;

  public PaymentController(
      StripeService stripe, @Value("${stripe.webhook.secret:}") String webhookSecret) {
    this.stripe = stripe;
    this.webhookSecret = webhookSecret;
  }

  @PostMapping("/create-session")
  public CheckoutSessionResponse create(
      @RequestParam Long orderId, @AuthenticationPrincipal Jwt jwt) {
    try {
      return stripe.createCheckoutSession(CurrentUser.id(jwt), orderId);
    } catch (StripeException e) {
      throw unavailable(e);
    }
  }

  @GetMapping("/session-status")
  public PaymentStatusResponse status(
      @RequestParam String sessionId, @AuthenticationPrincipal Jwt jwt) {
    try {
      return stripe.sessionStatus(CurrentUser.id(jwt), sessionId);
    } catch (StripeException e) {
      throw unavailable(e);
    }
  }

  @PostMapping("/cancel")
  public PaymentStatusResponse cancel(
      @RequestParam Long orderId, @AuthenticationPrincipal Jwt jwt) {
    try {
      return stripe.cancelOrder(CurrentUser.id(jwt), orderId, CurrentUser.isAdmin(jwt));
    } catch (StripeException e) {
      throw unavailable(e);
    }
  }

  @PostMapping("/refund")
  public PaymentStatusResponse refund(@RequestParam Long orderId) {
    try {
      return stripe.refundOrder(orderId);
    } catch (StripeException e) {
      throw unavailable(e);
    }
  }

  @SecurityRequirements
  @PostMapping("/webhook")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void webhook(
      @RequestBody String payload,
      @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
    if (webhookSecret.isBlank()) {
      throw new ServiceUnavailableException("Stripe webhooks are not configured.");
    }
    if (signature == null) {
      throw new BadRequestException("Missing Stripe-Signature header.");
    }
    try {
      stripe.handleEvent(Webhook.constructEvent(payload, signature, webhookSecret));
    } catch (SignatureVerificationException | IllegalArgumentException e) {
      log.warn("Rejected Stripe webhook with an invalid signature");
      throw new BadRequestException("Invalid event signature.");
    } catch (StripeException e) {
      throw unavailable(e);
    }
  }

  private PaymentProviderException unavailable(StripeException cause) {
    log.error(
        "Stripe request failed: status={}, code={}, requestId={}",
        cause.getStatusCode(),
        cause.getCode(),
        cause.getRequestId(),
        cause);
    return new PaymentProviderException("Payment is currently unavailable. Please try again.");
  }
}
