package com.aishop.backend.service.ai;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public final class McpRecordReader {

  private static final int MAX_DEPTH = 8;
  private static final List<String> ENVELOPE_KEYS =
      List.of(
          "structuredContent",
          "result",
          "products",
          "categories",
          "items",
          "data",
          "content",
          "text");

  private final ObjectMapper mapper;

  public McpRecordReader(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public List<JsonNode> readRecords(String raw) {
    try {
      return unwrap(mapper.readTree(raw), 0);
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Cannot read MCP catalog response", e);
    }
  }

  public JsonNode readObject(String raw, String requiredKey) {
    try {
      JsonNode found = find(mapper.readTree(raw), requiredKey, 0);
      if (found == null) {
        throw new IllegalStateException("Unexpected MCP response");
      }
      return found;
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Cannot read MCP response", e);
    }
  }

  private JsonNode find(JsonNode node, String requiredKey, int depth) {
    if (depth > MAX_DEPTH || node == null || node.isNull()) {
      return null;
    }
    if (node.isTextual()) {
      return find(mapper.readTree(node.asText()), requiredKey, depth + 1);
    }
    if (node.isArray()) {
      for (JsonNode child : node) {
        JsonNode found = find(child, requiredKey, depth + 1);
        if (found != null) {
          return found;
        }
      }
      return null;
    }
    if (!node.isObject()) {
      return null;
    }
    if (node.path("isError").asBoolean(false)) {
      throw new IllegalStateException("MCP tool reported an error");
    }
    if (node.has(requiredKey)) {
      return node;
    }
    for (String key : ENVELOPE_KEYS) {
      if (node.has(key)) {
        return find(node.get(key), requiredKey, depth + 1);
      }
    }
    return null;
  }

  private List<JsonNode> unwrap(JsonNode node, int depth) {
    if (depth > MAX_DEPTH || node == null || node.isNull()) {
      return List.of();
    }
    if (node.isTextual()) {
      return unwrap(mapper.readTree(node.asText()), depth + 1);
    }
    if (node.isArray()) {
      List<JsonNode> items = new ArrayList<>();
      for (JsonNode child : node) {
        items.addAll(unwrap(child, depth + 1));
      }
      return items;
    }
    if (!node.isObject()) {
      return List.of();
    }
    if (node.path("isError").asBoolean(false)) {
      throw new IllegalStateException("MCP tool reported an error");
    }
    if (node.has("id") && node.has("name")) {
      return List.of(node);
    }
    for (String key : ENVELOPE_KEYS) {
      if (node.has(key)) {
        return unwrap(node.get(key), depth + 1);
      }
    }
    throw new IllegalStateException("Unexpected MCP catalog response");
  }
}
