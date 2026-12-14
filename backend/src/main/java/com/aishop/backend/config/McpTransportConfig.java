package com.aishop.backend.config;

import com.aishop.backend.exception.UnauthorizedException;
import com.aishop.backend.web.RequestIdFilter;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.HashMap;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.servlet.function.ServerRequest;

@Configuration
public class McpTransportConfig {

  static final String USER_ID_KEY = "userId";
  static final String CHAT_REQUEST_ID_KEY = "chatRequestId";

  @Bean
  public WebMvcStreamableServerTransportProvider mcpTransport(JwtDecoder jwtDecoder) {

    return WebMvcStreamableServerTransportProvider.builder()
        .mcpEndpoint("/mcp")
        .contextExtractor(request -> {
          var context = new HashMap<String, Object>();
          context.put(USER_ID_KEY, authenticatedUserId(request, jwtDecoder));
          String requestId = requestId(request);
          if (requestId != null) {
            context.put(CHAT_REQUEST_ID_KEY, requestId);
          }
          return McpTransportContext.create(context);
        })
        .build();
  }

  static Long authenticatedUserId(ServerRequest request, JwtDecoder jwtDecoder) {
    String authorization = request.headers().firstHeader("Authorization");
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      throw new UnauthorizedException("Authentication required.");
    }

    Jwt jwt;
    try {
      jwt = jwtDecoder.decode(authorization.substring(7).trim());
    } catch (JwtException ex) {
      throw new UnauthorizedException("Invalid authentication token.");
    }

    try {
      return Long.valueOf(jwt.getSubject());
    } catch (NumberFormatException ex) {
      throw new UnauthorizedException("Invalid authentication token.");
    }
  }

  static String requestId(ServerRequest request) {
    return request
        .attribute(RequestIdFilter.ATTRIBUTE)
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .orElse(null);
  }
}
