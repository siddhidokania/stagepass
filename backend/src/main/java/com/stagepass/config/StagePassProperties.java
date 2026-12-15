package com.stagepass.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Validated
@ConfigurationProperties(prefix = "stagepass")
public record StagePassProperties(
        Cors cors,
        Hold hold,
        Idempotency idempotency,
        RateLimit rateLimit,
        Redis redis,
        Seed seed
) {

    public record Cors(List<String> allowedOrigins) {
    }

    public record Hold(@Min(10) long ttlSeconds, @Min(1) int maxSeatsPerRequest) {
    }

    public record Idempotency(@Min(1) long ttlHours, @Min(1) long inFlightLockSeconds) {
    }

    public record RateLimit(boolean enabled, @Min(1) int holdRequestsPerMinute) {
    }

    public record Redis(boolean keyspaceNotificationsEnabled) {
    }

    public record Seed(boolean enabled) {
    }
}
