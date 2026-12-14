package com.aishop.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public class RateLimitFilter extends OncePerRequestFilter {

  static final String LOGIN_PATH = "/api/auth/login";
  static final String CHAT_PATH = "/api/ai/chat";
  static final Pattern CONVERSATION_CHAT_PATH =
      Pattern.compile("^/api/ai/conversations/[^/]+/chat/?$");
  private static final int CLEANUP_THRESHOLD = 10_000;

  private record Rule(String name, int capacity, Duration period) {}

  private final Rule loginRule;
  private final Rule chatRule;
  private final boolean enabled;
  private final ProblemDetailSecurityHandler problems;
  private final LongSupplier nanoClock;
  private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();

  public RateLimitFilter(
      RateLimitProperties properties,
      ProblemDetailSecurityHandler problems,
      LongSupplier nanoClock) {
    this.enabled = properties.enabled();
    this.loginRule = new Rule("login", properties.loginCapacity(), properties.loginPeriod());
    this.chatRule = new Rule("chat", properties.chatCapacity(), properties.chatPeriod());
    this.problems = problems;
    this.nanoClock = nanoClock;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !enabled || !"POST".equals(request.getMethod()) || ruleFor(request) == null;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Rule rule = ruleFor(request);
    if (rule == chatRule && !isAuthenticated()) {
      chain.doFilter(request, response);
      return;
    }
    String key = rule.name() + ":" + clientKey(request, rule);
    long now = nanoClock.getAsLong();
    evictIdleBuckets(now);
    TokenBucket bucket =
        buckets.computeIfAbsent(key, k -> new TokenBucket(rule.capacity(), rule.period(), now));
    long waitNanos = bucket.tryConsume(now);
    if (waitNanos == 0) {
      chain.doFilter(request, response);
      return;
    }

    long retryAfterSeconds = Math.max(1, Duration.ofNanos(waitNanos).plusMillis(999).toSeconds());
    log.warn("Rate limit exceeded for {} requests, retryAfter={}s", rule.name(), retryAfterSeconds);
    response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
    problems.write(
        request,
        response,
        HttpStatus.TOO_MANY_REQUESTS,
        "Too Many Requests",
        "Too many requests. Please try again later.");
  }

  private Rule ruleFor(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (LOGIN_PATH.equals(path)) {
      return loginRule;
    }
    return isChatPath(path) ? chatRule : null;
  }

  static boolean isChatPath(String path) {
    return CHAT_PATH.equals(path) || CONVERSATION_CHAT_PATH.matcher(path).matches();
  }

  private static String clientKey(HttpServletRequest request, Rule rule) {
    if (rule.name().equals("chat") && isAuthenticated()) {
      return "user:" + SecurityContextHolder.getContext().getAuthentication().getName();
    }
    return "ip:" + request.getRemoteAddr();
  }

  private static boolean isAuthenticated() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.isAuthenticated()
        && authentication.getName() != null;
  }

  private void evictIdleBuckets(long now) {
    if (buckets.size() > CLEANUP_THRESHOLD) {
      buckets.values().removeIf(bucket -> bucket.isIdle(now));
    }
  }
}
