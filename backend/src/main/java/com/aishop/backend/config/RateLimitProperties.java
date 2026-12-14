package com.aishop.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("10") int loginCapacity,
    @DefaultValue("1m") Duration loginPeriod,
    @DefaultValue("20") int chatCapacity,
    @DefaultValue("1m") Duration chatPeriod) {}
