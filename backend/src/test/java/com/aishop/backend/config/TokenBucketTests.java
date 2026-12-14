package com.aishop.backend.config;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenBucketTests {

  private static final long SECOND = Duration.ofSeconds(1).toNanos();

  @Test
  void allowsBurstUpToCapacityThenRejectsWithWaitTime() {
    var bucket = new TokenBucket(3, Duration.ofSeconds(3), 0);
    for (int i = 0; i < 3; i++) {
      assertEquals(0, bucket.tryConsume(0));
    }
    long wait = bucket.tryConsume(0);
    assertEquals(SECOND, wait);
  }

  @Test
  void refillsOverTimeButNeverBeyondCapacity() {
    var bucket = new TokenBucket(2, Duration.ofSeconds(2), 0);
    assertEquals(0, bucket.tryConsume(0));
    assertEquals(0, bucket.tryConsume(0));
    assertTrue(bucket.tryConsume(0) > 0);
    assertEquals(0, bucket.tryConsume(SECOND));
    long later = 100 * SECOND;
    assertEquals(0, bucket.tryConsume(later));
    assertEquals(0, bucket.tryConsume(later));
    assertTrue(bucket.tryConsume(later) > 0);
  }

  @Test
  void idleBucketsAreDetected() {
    var bucket = new TokenBucket(2, Duration.ofSeconds(2), 0);
    bucket.tryConsume(0);
    assertFalse(bucket.isIdle(SECOND));
    assertTrue(bucket.isIdle(10 * SECOND));
  }
}
