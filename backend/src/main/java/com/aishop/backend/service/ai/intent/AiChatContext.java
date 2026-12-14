package com.aishop.backend.service.ai.intent;

import com.aishop.backend.dto.AiChatRequest;
import com.aishop.backend.service.AiToolPolicy;
import java.util.List;
import org.springframework.ai.tool.ToolCallback;

public record AiChatContext(
    String message,
    List<AiChatRequest.ChatTurn> history,
    AiToolPolicy.Routing routing,
    ToolCallback[] tools,
    Long userId,
    String requestId) {

  public AiToolPolicy.Intent intent() {
    return routing.intent();
  }
}
