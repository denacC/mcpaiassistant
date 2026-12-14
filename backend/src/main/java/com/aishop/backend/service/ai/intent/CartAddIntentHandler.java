package com.aishop.backend.service.ai.intent;

import com.aishop.backend.service.AiToolPolicy;
import com.aishop.backend.service.CartAddMcpService;
import java.util.Optional;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(10)
public class CartAddIntentHandler implements AiIntentHandler {

  private final CartAddMcpService cartAddMcpService;

  public CartAddIntentHandler(CartAddMcpService cartAddMcpService) {
    this.cartAddMcpService = cartAddMcpService;
  }

  @Override
  public boolean supports(AiToolPolicy.Intent intent) {
    return intent == AiToolPolicy.Intent.CART_ADD;
  }

  @Override
  public Optional<String> handle(AiChatContext context) {
    return Optional.of(
        cartAddMcpService.prepare(
            context.message(),
            context.history(),
            context.tools(),
            context.userId(),
            context.requestId()));
  }
}
