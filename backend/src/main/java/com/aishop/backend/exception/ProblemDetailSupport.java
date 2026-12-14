package com.aishop.backend.exception;

import com.aishop.backend.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;

public final class ProblemDetailSupport {

  public static final String REQUEST_ID_PROPERTY = "requestId";
  public static final String TIMESTAMP_PROPERTY = "timestamp";

  private ProblemDetailSupport() {}

  public static void enrich(ProblemDetail problem, HttpServletRequest request) {
    if (problem.getInstance() == null && request != null) {
      problem.setInstance(URI.create(request.getRequestURI()));
    }
    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
    if (requestId == null
        && request != null
        && request.getAttribute(RequestIdFilter.ATTRIBUTE) instanceof String attribute) {
      requestId = attribute;
    }
    if (requestId != null) {
      problem.setProperty(REQUEST_ID_PROPERTY, requestId);
    }
    problem.setProperty(TIMESTAMP_PROPERTY, Instant.now().toString());
  }

  public static Map<String, Object> toMap(ProblemDetail problem) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (problem.getType() != null) {
      body.put("type", problem.getType().toString());
    }
    body.put("title", problem.getTitle());
    body.put("status", problem.getStatus());
    if (problem.getDetail() != null) {
      body.put("detail", problem.getDetail());
    }
    if (problem.getInstance() != null) {
      body.put("instance", problem.getInstance().toString());
    }
    if (problem.getProperties() != null) {
      problem.getProperties().forEach(body::putIfAbsent);
    }
    return body;
  }
}
