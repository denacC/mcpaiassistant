package com.aishop.backend.service.ai.intent;

import com.aishop.backend.service.AiToolPolicy;
import com.aishop.backend.service.CatalogMcpAnswerService;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Order(30)
public class CatalogIntentHandler implements AiIntentHandler {

  private final CatalogMcpAnswerService catalogMcpAnswerService;

  public CatalogIntentHandler(CatalogMcpAnswerService catalogMcpAnswerService) {
    this.catalogMcpAnswerService = catalogMcpAnswerService;
  }

  @Override
  public boolean supports(AiToolPolicy.Intent intent) {
    return intent == AiToolPolicy.Intent.CATALOG;
  }

  @Override
  public Optional<String> handle(AiChatContext context) {
    Optional<String> answer =
        Optional.ofNullable(catalogMcpAnswerService.tryAnswer(context.message(), context.tools()));
    answer.ifPresent(ignored ->
        log.debug("Direct MCP catalog lookup answered chatRequestId={}", context.requestId()));
    return answer;
  }
}
