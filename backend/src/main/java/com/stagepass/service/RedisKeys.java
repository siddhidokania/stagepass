package com.stagepass.service;

import java.util.Optional;
import java.util.UUID;

/** Central definition of every Redis key used by StagePass. */
public final class RedisKeys {

    public static final String SEAT_LOCK_PREFIX = "seat_lock:";
    public static final String IDEMPOTENCY_PREFIX = "idempotency:";
    public static final String IDEMPOTENCY_LOCK_PREFIX = "idempotency_lock:";
    public static final String RATE_LIMIT_PREFIX = "rate_limit:hold:";
    public static final String LOGIN_FAILURES_PREFIX = "login_failures:";

    private RedisKeys() {
    }

    public static String seatLock(UUID eventId, UUID seatId) {
        return SEAT_LOCK_PREFIX + eventId + ":" + seatId;
    }

    public static String idempotency(String key) {
        return IDEMPOTENCY_PREFIX + key;
    }

    public static String idempotencyLock(String key) {
        return IDEMPOTENCY_LOCK_PREFIX + key;
    }

    public static String loginFailures(String email) {
        return LOGIN_FAILURES_PREFIX + email;
    }

    public static String rateLimit(String dimension, String identity) {
        return RATE_LIMIT_PREFIX + dimension + ":" + identity;
    }

    /** Parses seat_lock:{eventId}:{seatId}. */
    public static Optional<SeatLockKey> parseSeatLock(String key) {
        if (key == null || !key.startsWith(SEAT_LOCK_PREFIX)) {
            return Optional.empty();
        }
        String[] parts = key.substring(SEAT_LOCK_PREFIX.length()).split(":");
        if (parts.length != 2) {
            return Optional.empty();
        }
        try {
            return Optional.of(new SeatLockKey(UUID.fromString(parts[0]), UUID.fromString(parts[1])));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public record SeatLockKey(UUID eventId, UUID seatId) {
    }
}
