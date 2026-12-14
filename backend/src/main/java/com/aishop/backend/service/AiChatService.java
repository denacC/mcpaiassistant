package com.aishop.backend.service;

import com.aishop.backend.dto.AiChatRequest;
import com.aishop.backend.dto.AiChatResponse;
import com.aishop.backend.dto.AiChatResponse.PendingActionResponse;
import com.aishop.backend.dto.CartActionRequest;
import com.aishop.backend.service.PendingCartActionService.PendingAction;
import com.aishop.backend.service.ai.CartProposalMessages;
import com.aishop.backend.service.ai.CustomerReplyGuard;
import com.aishop.backend.service.ai.intent.AiChatContext;
import com.aishop.backend.service.ai.intent.AiIntentHandler;
import com.aishop.backend.web.RequestIdFilter;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AiChatService {

  static final String NO_TOOLS_REPLY =
      "Trenutno ne mogu obraditi zahtjev. Pokušajte ponovo. Korpa nije promijenjena.";

  private final McpClientService mcpClientService;
  private final PendingCartActionService pendingCartActionService;
  private final List<AiIntentHandler> intentHandlers;

  public AiChatService(
      McpClientService mcpClientService,
      PendingCartActionService pendingCartActionService,
      List<AiIntentHandler> intentHandlers) {
    this.mcpClientService = mcpClientService;
    this.pendingCartActionService = pendingCartActionService;
    this.intentHandlers = List.copyOf(intentHandlers);
  }

  public AiChatResponse chat(
      String message, String accessToken, Long userId, List<AiChatRequest.ChatTurn> history) {

    String quickReply = AiSmallTalk.reply(message);
    if (quickReply != null) {
      return new AiChatResponse(quickReply);
    }

    String requestId = currentRequestId();
    log.info("AI chat started: chatRequestId={}, userId={}", requestId, userId);
    AiToolPolicy.Routing routing = AiToolPolicy.route(message, history);
    AiToolPolicy.Intent intent = routing.intent();

    String reply =
        mcpClientService.withClient(
            accessToken,
            requestId,
            mcpClient -> {
              ToolCallback[] allowedTools =
                  permittedTools(
                      SyncMcpToolCallbackProvider.builder()
                          .addMcpClient(mcpClient)
                          .build()
                          .getToolCallbacks(),
                      intent);

              if (allowedTools.length == 0) {
                log.warn(
                    "No MCP tools permitted for intent={}, chatRequestId={}", intent, requestId);
                return NO_TOOLS_REPLY;
              }

              return dispatch(
                  new AiChatContext(message, history, routing, allowedTools, userId, requestId));
            });
    reply = Objects.requireNonNullElse(reply, "");

    List<PendingActionResponse> proposals =
        pendingCartActionService.forRequest(userId, requestId).stream()
            .map(CartProposalMessages::toResponse)
            .toList();

    if (!AiToolPolicy.isMutation(intent) && !proposals.isEmpty()) {
      throw new IllegalStateException("Unexpected cart proposal for read-only AI request");
    }

    if (proposals.isEmpty()) {
      return new AiChatResponse(CustomerReplyGuard.withoutProposal(intent, message, reply));
    }
    return new AiChatResponse(
        CartProposalMessages.forProposals(proposals), proposals.getFirst(), proposals);
  }

  public AiChatResponse prepareCartAction(Long userId, CartActionRequest request) {
    PendingAction action =
        pendingCartActionService.create(
            userId, request.type(), request.productId(), request.itemId(), request.quantity());

    return new AiChatResponse(
        CartProposalMessages.forAction(action), CartProposalMessages.toResponse(action));
  }

  private String dispatch(AiChatContext context) {
    for (AiIntentHandler handler : intentHandlers) {
      if (!handler.supports(context.intent())) {
        continue;
      }
      Optional<String> reply = handler.handle(context);
      if (reply.isPresent()) {
        log.debug(
            "Intent {} answered by {} for chatRequestId={}",
            context.intent(),
            handler.getClass().getSimpleName(),
            context.requestId());
        return reply.get();
      }
    }
    throw new IllegalStateException("No AI intent handler answered intent " + context.intent());
  }

  private static ToolCallback[] permittedTools(ToolCallback[] tools, AiToolPolicy.Intent intent) {
    ToolCallback[] allowed =
        Arrays.stream(tools)
            .filter(tool -> AiToolPolicy.permitted(tool.getToolDefinition().name(), intent))
            .toArray(ToolCallback[]::new);
    if (log.isDebugEnabled()) {
      log.debug(
          "MCP intent={}, allowed tools={}",
          intent,
          Arrays.stream(allowed).map(tool -> tool.getToolDefinition().name()).toList());
    }
    return allowed;
  }

  private static String currentRequestId() {
    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
    return requestId != null ? requestId : UUID.randomUUID().toString();
  }
}
