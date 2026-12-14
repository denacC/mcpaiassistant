package com.aishop.backend.service.ai.intent;

import com.aishop.backend.dto.AiChatRequest;
import com.aishop.backend.service.AiToolPolicy;
import com.aishop.backend.service.ai.AiSystemPrompt;
import com.aishop.backend.service.ai.CustomerReplyGuard;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class LanguageModelIntentHandler implements AiIntentHandler {

  static final int MAX_HISTORY_TURNS = 6;

  static final int MAX_TURN_LENGTH = 500;

  static final String ROUTING_FAILURE_REPLY =
      "Nisam uspio obraditi zahtjev. Molim vas pojasnite šta želite. Korpa nije promijenjena.";

  private final ChatClient chatClient;

  public LanguageModelIntentHandler(ChatClient.Builder chatClientBuilder) {
    this.chatClient = chatClientBuilder.defaultSystem(AiSystemPrompt.TEXT).build();
  }

  @Override
  public boolean supports(AiToolPolicy.Intent intent) {
    return true;
  }

  @Override
  public Optional<String> handle(AiChatContext context) {
    List<Message> conversation = conversation(context);
    String response =
        modelReply(
            () ->
                chatClient.prompt().messages(conversation).tools(context.tools()).call().content(),
            context.intent(),
            context.requestId());
    return Optional.of(CustomerReplyGuard.sanitize(response));
  }

  static List<Message> conversation(AiChatContext context) {
    List<Message> conversation = new ArrayList<>();
    List<AiChatRequest.ChatTurn> history = context.history();
    if (history != null) {
      for (var turn :
          history.subList(Math.max(0, history.size() - MAX_HISTORY_TURNS), history.size())) {
        String content = turn.content();
        if (content.length() > MAX_TURN_LENGTH) {
          content = content.substring(0, MAX_TURN_LENGTH);
        }
        if ("user".equals(turn.role())) {
          conversation.add(new UserMessage(content));
        } else if ("assistant".equals(turn.role())) {
          conversation.add(new AssistantMessage(content));
        }
      }
    }
    conversation.add(new UserMessage(context.message()));
    conversation.add(
        new SystemMessage(
            AiSystemPrompt.toolRestriction(AiToolPolicy.allowedToolNames(context.intent()))));
    return conversation;
  }

  public static String modelReply(
      Supplier<String> call, AiToolPolicy.Intent intent, String requestId) {
    try {
      return call.get();
    } catch (RuntimeException ex) {
      Throwable cause = ex;
      for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
        if (cause instanceof IllegalStateException) {
          log.warn(
              "Model/tool routing failure: intent={}, chatRequestId={}, exception={}",
              intent,
              requestId,
              cause.getClass().getSimpleName());
          return ROUTING_FAILURE_REPLY;
        }
      }
      throw ex;
    }
  }
}
