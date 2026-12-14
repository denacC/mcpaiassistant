package com.aishop.backend.service;

import com.aishop.backend.service.ai.intent.CartAddIntentHandler;
import com.aishop.backend.service.ai.intent.CartModifyIntentHandler;
import com.aishop.backend.service.ai.intent.CatalogIntentHandler;
import com.aishop.backend.service.ai.intent.LanguageModelIntentHandler;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;

final class AiChatServiceFixtures {

  private AiChatServiceFixtures() {}

  static AiChatService chatService(
      ChatClient.Builder chatClientBuilder,
      McpClientService mcpClientService,
      PendingCartActionService pendingCartActionService,
      CatalogMcpAnswerService catalogMcpAnswerService,
      CartAddMcpService cartAddMcpService,
      CartModifyMcpService cartModifyMcpService) {
    return new AiChatService(
        mcpClientService,
        pendingCartActionService,
        List.of(
            new CartAddIntentHandler(cartAddMcpService),
            new CartModifyIntentHandler(cartModifyMcpService),
            new CatalogIntentHandler(catalogMcpAnswerService),
            new LanguageModelIntentHandler(chatClientBuilder)));
  }
}
