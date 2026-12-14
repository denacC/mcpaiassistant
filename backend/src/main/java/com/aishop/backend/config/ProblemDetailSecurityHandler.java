package com.aishop.backend.config;

import com.aishop.backend.exception.ProblemDetailSupport;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public class ProblemDetailSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  static final String UNAUTHORIZED_DETAIL = "Authentication required.";
  static final String FORBIDDEN_DETAIL = "You do not have permission to perform this action.";

  private final AuthenticationEntryPoint bearerEntryPoint =
      new BearerTokenAuthenticationEntryPoint();
  private final AccessDeniedHandler bearerAccessDeniedHandler =
      new BearerTokenAccessDeniedHandler();
  private final ObjectMapper objectMapper;

  public ProblemDetailSecurityHandler(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException, ServletException {
    bearerEntryPoint.commence(request, response, authException);
    log.debug(
        "Request {} {} rejected with status 401: {}",
        request.getMethod(),
        request.getRequestURI(),
        authException.getMessage());
    write(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized", UNAUTHORIZED_DETAIL);
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException, ServletException {
    bearerAccessDeniedHandler.handle(request, response, accessDeniedException);
    log.debug(
        "Request {} {} rejected with status 403: {}",
        request.getMethod(),
        request.getRequestURI(),
        accessDeniedException.getMessage());
    write(request, response, HttpStatus.FORBIDDEN, "Forbidden", FORBIDDEN_DETAIL);
  }

  void write(
      HttpServletRequest request,
      HttpServletResponse response,
      HttpStatus status,
      String title,
      String detail)
      throws IOException {
    if (response.isCommitted()) {
      return;
    }
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    ProblemDetailSupport.enrich(problem, request);

    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    objectMapper.writeValue(response.getOutputStream(), ProblemDetailSupport.toMap(problem));
  }
}
