package com.aishop.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aishop.backend.exception.UnauthorizedException;
import com.aishop.backend.web.RequestIdFilter;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.servlet.function.ServerRequest;

class McpTransportConfigTests {

  private final JwtDecoder decoder = mock(JwtDecoder.class);

  @Test
  void missingBearerTokenIsUnauthorizedProblem() {
    UnauthorizedException ex =
        assertThrows(
            UnauthorizedException.class,
            () -> McpTransportConfig.authenticatedUserId(request(null), decoder));
    assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    assertEquals("Authentication required.", ex.getBody().getDetail());
  }

  @Test
  void invalidTokenIsUnauthorizedProblem() {
    when(decoder.decode("bad")).thenThrow(new BadJwtException("expired"));
    UnauthorizedException ex =
        assertThrows(
            UnauthorizedException.class,
            () -> McpTransportConfig.authenticatedUserId(request("Bearer bad"), decoder));
    assertEquals("Invalid authentication token.", ex.getBody().getDetail());
  }

  @Test
  void validTokenYieldsUserIdEvenWithNonUuidRequestId() {
    when(decoder.decode("good")).thenReturn(jwt("7"));
    MockHttpServletRequest servlet = servletRequest("Bearer good");
    servlet.addHeader(RequestIdFilter.HEADER, "trace-123");
    servlet.setAttribute(RequestIdFilter.ATTRIBUTE, "trace-123");
    ServerRequest request = ServerRequest.create(servlet, List.of());

    assertEquals(7L, McpTransportConfig.authenticatedUserId(request, decoder));
    assertEquals("trace-123", McpTransportConfig.requestId(request));
  }

  @Test
  void requestIdIsAbsentWithoutFilterAttribute() {
    assertNull(McpTransportConfig.requestId(request("Bearer good")));
  }

  private static ServerRequest request(String authorization) {
    return ServerRequest.create(servletRequest(authorization), List.of());
  }

  private static MockHttpServletRequest servletRequest(String authorization) {
    MockHttpServletRequest servlet = new MockHttpServletRequest("POST", "/mcp");
    if (authorization != null) {
      servlet.addHeader("Authorization", authorization);
    }
    return servlet;
  }

  private static Jwt jwt(String subject) {
    return Jwt.withTokenValue("token")
        .header("alg", "HS256")
        .subject(subject)
        .issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(60))
        .build();
  }
}
