package com.aishop.backend.config;

import com.stripe.Stripe;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class StripeConfig {

  @Value("${stripe.api.key:}")
  private String stripeApiKey;

  @PostConstruct
  public void init() {
    if (stripeApiKey.isBlank()) {
      log.warn("STRIPE_API_KEY is not set; payments run in mock mode and checkout is disabled");
      return;
    }
    Stripe.apiKey = stripeApiKey;
  }
}
