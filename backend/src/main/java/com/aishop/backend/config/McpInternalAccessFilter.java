package com.aishop.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public class McpInternalAccessFilter extends OncePerRequestFilter {

  private final McpInternalToken token;
  private final ProblemDetailSecurityHandler problems;

  public McpInternalAccessFilter(McpInternalToken token, ProblemDetailSecurityHandler problems) {
    this.token = token;
    this.problems = problems;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return !"/mcp".equals(path) && !path.startsWith("/mcp/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (token.matches(request.getHeader(McpInternalToken.HEADER))) {
      chain.doFilter(request, response);
      return;
    }
    log.warn("Rejected external access to the MCP endpoint");
    problems.write(
        request,
        response,
        HttpStatus.FORBIDDEN,
        "Forbidden",
        ProblemDetailSecurityHandler.FORBIDDEN_DETAIL);
  }
}
