package com.aishop.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.stripe.Stripe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class StripeConfigTests {
  String original;

  @BeforeEach
  void save() {
    original = Stripe.apiKey;
    Stripe.apiKey = null;
  }

  @AfterEach
  void restore() {
    Stripe.apiKey = original;
  }

  @Test
  void blankKeyDoesNotSetStripeApiKey() {
    StripeConfig config = new StripeConfig();
    ReflectionTestUtils.setField(config, "stripeApiKey", "");
    config.init();
    assertEquals(null, Stripe.apiKey);
  }

  @Test
  void configuredKeyIsApplied() {
    StripeConfig config = new StripeConfig();
    ReflectionTestUtils.setField(config, "stripeApiKey", "sk_test_abc");
    config.init();
    assertEquals("sk_test_abc", Stripe.apiKey);
  }
}
