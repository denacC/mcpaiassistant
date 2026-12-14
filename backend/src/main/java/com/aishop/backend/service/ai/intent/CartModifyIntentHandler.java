package com.aishop.backend.service.ai.intent;

import com.aishop.backend.service.AiToolPolicy;
import com.aishop.backend.service.CartModifyMcpService;
import java.util.Optional;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(20)
public class CartModifyIntentHandler implements AiIntentHandler {

  private final CartModifyMcpService cartModifyMcpService;

  public CartModifyIntentHandler(CartModifyMcpService cartModifyMcpService) {
    this.cartModifyMcpService = cartModifyMcpService;
  }

  @Override
  public boolean supports(AiToolPolicy.Intent intent) {
    return intent == AiToolPolicy.Intent.CART_UPDATE || intent == AiToolPolicy.Intent.CART_REMOVE;
  }

  @Override
  public Optional<String> handle(AiChatContext context) {
    return Optional.of(
        cartModifyMcpService.prepare(
            context.routing().command(),
            context.history(),
            context.tools(),
            context.intent(),
            context.requestId()));
  }
}
