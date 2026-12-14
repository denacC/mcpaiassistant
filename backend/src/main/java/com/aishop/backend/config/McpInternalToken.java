package com.aishop.backend.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

public final class McpInternalToken {

  public static final String HEADER = "X-Internal-MCP-Token";

  private final String value;

  public McpInternalToken(String configured) {
    this.value = configured == null || configured.isBlank() ? randomValue() : configured;
  }

  public String value() {
    return value;
  }

  public boolean matches(String candidate) {
    return candidate != null
        && MessageDigest.isEqual(
            value.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
  }

  private static String randomValue() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  @Override
  public String toString() {
    return "McpInternalToken[redacted]";
  }
}
