package com.aishop.backend.service.ai;

import org.springframework.ai.tool.ToolCallback;

public final class McpToolCallbacks {

  private McpToolCallbacks() {}

  public static ToolCallback find(ToolCallback[] callbacks, String name) {
    if (callbacks == null) {
      return null;
    }
    for (ToolCallback callback : callbacks) {
      String actual = callback.getToolDefinition().name();
      if (actual.equals(name) || actual.endsWith("_" + name) || actual.endsWith("." + name)) {
        return callback;
      }
    }
    return null;
  }
}
