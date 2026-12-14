package com.aishop.backend.mcp;

import com.aishop.backend.dto.OrderSummaryResponse;
import com.aishop.backend.service.OrderService;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class OrderMcpTools {

  private final OrderService orderService;

  public OrderMcpTools(OrderService orderService) {
    this.orderService = orderService;
  }

  @McpTool(
      name = "getMyOrders",
      description =
          """
          Get the order history of the currently
          authenticated AIShop user.

          Returns only the order number, status
          and total amount of each order, newest first.
          Delivery address, e-mail and phone number
          are never included.

          All amounts are in BAM (KM).

          Use this tool when the customer asks
          about their previous orders or
          the status of their orders.

          This tool is read-only.
          """,
      annotations =
          @McpTool.McpAnnotations(
              readOnlyHint = true,
              destructiveHint = false,
              idempotentHint = true,
              openWorldHint = false))
  @Transactional(readOnly = true)
  public List<OrderSummaryResponse> getMyOrders(McpSyncServerExchange exchange) {

    Object userIdValue = exchange.transportContext().get("userId");

    if (!(userIdValue instanceof Long userId)) {
      throw new SecurityException("Authenticated user is required");
    }

    log.debug("MCP getMyOrders called for userId={}", userId);

    List<OrderSummaryResponse> orders = orderService.getMyOrderSummaries(userId);

    log.debug("MCP getMyOrders returned {} orders", orders.size());

    return orders;
  }
}
