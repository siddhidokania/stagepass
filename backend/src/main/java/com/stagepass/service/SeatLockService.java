package com.stagepass.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.StringRedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Distributed seat locks backed by Redis.
 * <p>
 * A hold is the key {@code seat_lock:{eventId}:{seatId}} whose value is the owning sessionId and whose TTL is the
 * hold duration. Locks are acquired with {@code SET key sessionId NX EX ttl}; because SET NX is atomic in Redis,
 * exactly one session can own a seat at any instant, across any number of backend replicas.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeatLockService {

    private static final int MAX_ACQUIRE_ATTEMPTS = 3;

    private final StringRedisTemplate redis;
    private final RedisScript<Long> compareAndDeleteScript;

    /**
     * All-or-nothing acquisition. Seats already locked by the same session are treated as owned and get their TTL
     * refreshed. If any seat is locked by another session, every lock acquired by this call is rolled back
     * (compare-and-delete, so we can never remove somebody else's lock) and the conflicting seat is reported.
     * <p>
     * Seats are always locked in a canonical (sorted) order. Without this, two sessions requesting overlapping
     * seats in different orders could each grab one seat, collide, and both roll back (live-lock with zero
     * winners). With a global order the first contended seat acts as a gate, so exactly one session wins.
     */
    public AcquireResult acquireAll(UUID eventId, List<UUID> seatIds, String sessionId, Duration ttl) {
        List<UUID> acquired = new ArrayList<>();
        List<UUID> alreadyOwned = new ArrayList<>();
        List<UUID> ordered = seatIds.stream().sorted().toList();

        for (UUID seatId : ordered) {
            String key = RedisKeys.seatLock(eventId, seatId);
            LockOutcome outcome = tryLock(key, sessionId, ttl);
            switch (outcome) {
                case ACQUIRED -> acquired.add(seatId);
                case ALREADY_OWNED -> alreadyOwned.add(seatId);
                case HELD_BY_OTHER -> {
                    int rolledBack = releaseAll(eventId, acquired, sessionId).size();
                    log.debug("Hold conflict on seat {} for session {}; rolled back {} locks", seatId, sessionId, rolledBack);
                    return AcquireResult.conflict(seatId);
                }
            }
        }
        return AcquireResult.success(acquired, alreadyOwned);
    }

    private LockOutcome tryLock(String key, String sessionId, Duration ttl) {
        for (int attempt = 0; attempt < MAX_ACQUIRE_ATTEMPTS; attempt++) {
            // SET seat_lock:{eventId}:{seatId} {sessionId} NX EX {ttl}
            Boolean set = redis.opsForValue().setIfAbsent(key, sessionId, ttl);
            if (Boolean.TRUE.equals(set)) {
                return LockOutcome.ACQUIRED;
            }
            String owner = redis.opsForValue().get(key);
            if (owner == null) {
                // The previous hold expired between SET NX and GET: retry the atomic SET NX.
                continue;
            }
            if (owner.equals(sessionId)) {
                redis.expire(key, ttl);
                return LockOutcome.ALREADY_OWNED;
            }
            return LockOutcome.HELD_BY_OTHER;
        }
        return LockOutcome.HELD_BY_OTHER;
    }

    /** Deletes the given locks only where they are still owned by {@code sessionId}. Returns the released seats. */
    public List<UUID> releaseAll(UUID eventId, Collection<UUID> seatIds, String sessionId) {
        List<UUID> released = new ArrayList<>();
        for (UUID seatId : seatIds) {
            Long deleted = redis.execute(compareAndDeleteScript, List.of(RedisKeys.seatLock(eventId, seatId)), sessionId);
            if (deleted != null && deleted > 0) {
                released.add(seatId);
            }
        }
        return released;
    }

    /** Current lock owner and remaining TTL for each seat (pipelined GET + PTTL). Seats without a lock are omitted. */
    public Map<UUID, LockState> snapshot(UUID eventId, List<UUID> seatIds) {
        if (seatIds.isEmpty()) {
            return Map.of();
        }
        List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection conn = (StringRedisConnection) connection;
            for (UUID seatId : seatIds) {
                String key = RedisKeys.seatLock(eventId, seatId);
                conn.get(key);
                conn.pTtl(key);
            }
            return null;
        });

        Map<UUID, LockState> states = new LinkedHashMap<>();
        for (int i = 0; i < seatIds.size(); i++) {
            Object owner = results.get(i * 2);
            Object pttl = results.get(i * 2 + 1);
            if (owner != null) {
                long ttlMillis = pttl instanceof Number n ? n.longValue() : -1L;
                states.put(seatIds.get(i), new LockState(owner.toString(), ttlMillis));
            }
        }
        return states;
    }

    /** Owner per seat via a single MGET (null entries for unlocked seats). */
    public Map<UUID, String> owners(UUID eventId, List<UUID> seatIds) {
        if (seatIds.isEmpty()) {
            return Map.of();
        }
        List<String> keys = seatIds.stream().map(id -> RedisKeys.seatLock(eventId, id)).toList();
        List<String> values = redis.opsForValue().multiGet(keys);
        Map<UUID, String> owners = new LinkedHashMap<>();
        for (int i = 0; i < seatIds.size(); i++) {
            owners.put(seatIds.get(i), values == null ? null : values.get(i));
        }
        return owners;
    }

    public long countLocked(UUID eventId, List<UUID> seatIds) {
        return owners(eventId, seatIds).values().stream().filter(Objects::nonNull).count();
    }

    private enum LockOutcome {
        ACQUIRED,
        ALREADY_OWNED,
        HELD_BY_OTHER
    }

    public record LockState(String ownerSessionId, long ttlMillis) {
    }

    public record AcquireResult(boolean success, List<UUID> acquired, List<UUID> alreadyOwned, UUID conflictingSeatId) {

        static AcquireResult success(List<UUID> acquired, List<UUID> alreadyOwned) {
            return new AcquireResult(true, List.copyOf(acquired), List.copyOf(alreadyOwned), null);
        }

        static AcquireResult conflict(UUID seatId) {
            return new AcquireResult(false, List.of(), List.of(), seatId);
        }
    }
}
