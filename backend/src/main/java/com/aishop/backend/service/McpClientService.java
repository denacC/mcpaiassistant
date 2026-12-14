package com.aishop.backend.service;

import com.aishop.backend.config.McpInternalToken;
import com.aishop.backend.web.RequestIdFilter;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class McpClientService {

  private final String mcpBaseUrl;
  private final McpInternalToken internalToken;

  public McpClientService(
      @Value("${app.mcp.base-url}") String mcpBaseUrl, McpInternalToken internalToken) {

    this.mcpBaseUrl = mcpBaseUrl;
    this.internalToken = internalToken;
  }

  public <T> T withClient(
      String accessToken, String requestId, Function<McpSyncClient, T> operation) {

    var transport =
        HttpClientStreamableHttpTransport.builder(mcpBaseUrl)
            .endpoint("/mcp")
            .requestBuilder(
                HttpRequest.newBuilder()
                    .header("Authorization", "Bearer " + accessToken)
                    .header(McpInternalToken.HEADER, internalToken.value())
                    .header(RequestIdFilter.HEADER, requestId))
            .build();

    McpSyncClient client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(30)).build();

    try {

      client.initialize();
      log.debug("MCP client initialized for chatRequestId={}", requestId);

      return operation.apply(client);

    } finally {

      client.closeGracefully();
    }
  }
}
