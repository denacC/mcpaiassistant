package com.aishop.backend.config;

import java.time.Duration;

final class TokenBucket {

  private final long capacity;
  private final long nanosPerToken;
  private double tokens;
  private long lastRefillNanos;
  private long lastAccessNanos;

  TokenBucket(long capacity, Duration period, long nowNanos) {
    this.capacity = capacity;
    this.nanosPerToken = Math.max(1, period.toNanos() / capacity);
    this.tokens = capacity;
    this.lastRefillNanos = nowNanos;
    this.lastAccessNanos = nowNanos;
  }

  synchronized long tryConsume(long nowNanos) {
    long elapsed = nowNanos - lastRefillNanos;
    if (elapsed > 0) {
      tokens = Math.min(capacity, tokens + (double) elapsed / nanosPerToken);
      lastRefillNanos = nowNanos;
    }
    lastAccessNanos = nowNanos;
    if (tokens >= 1) {
      tokens -= 1;
      return 0;
    }
    return (long) Math.ceil((1 - tokens) * nanosPerToken);
  }

  synchronized boolean isIdle(long nowNanos) {
    return nowNanos - lastAccessNanos > nanosPerToken * capacity;
  }
}
