package com.stagepass.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeatLockServiceTest {

    private static final Duration TTL = Duration.ofSeconds(300);

    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private RedisScript<Long> compareAndDelete;

    private SeatLockService service;
    private final UUID eventId = UUID.randomUUID();
    private final UUID seat1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final UUID seat2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private final UUID seat3 = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @BeforeEach
    void setUp() {
        lenient().when(redis.opsForValue()).thenReturn(valueOps);
        service = new SeatLockService(redis, compareAndDelete);
    }

    @Test
    void acquiresEverySeatWithSetNxEx() {
        when(valueOps.setIfAbsent(RedisKeys.seatLock(eventId, seat1), "s1", TTL)).thenReturn(true);
        when(valueOps.setIfAbsent(RedisKeys.seatLock(eventId, seat2), "s1", TTL)).thenReturn(true);

        SeatLockService.AcquireResult result = service.acquireAll(eventId, List.of(seat1, seat2), "s1", TTL);

        assertThat(result.success()).isTrue();
        assertThat(result.acquired()).containsExactly(seat1, seat2);
        verify(redis, never()).execute(eq(compareAndDelete), anyList(), eq("s1"));
    }

    @Test
    void rollsBackAcquiredLocksWhenAnySeatIsHeldByAnotherSession() {
        when(valueOps.setIfAbsent(RedisKeys.seatLock(eventId, seat1), "s1", TTL)).thenReturn(true);
        when(valueOps.setIfAbsent(RedisKeys.seatLock(eventId, seat2), "s1", TTL)).thenReturn(false);
        when(valueOps.get(RedisKeys.seatLock(eventId, seat2))).thenReturn("other-session");
        when(redis.execute(compareAndDelete, List.of(RedisKeys.seatLock(eventId, seat1)), "s1")).thenReturn(1L);

        // Passed out of order on purpose: locks are always taken in sorted seat-id order.
        SeatLockService.AcquireResult result = service.acquireAll(eventId, List.of(seat3, seat2, seat1), "s1", TTL);

        assertThat(result.success()).isFalse();
        assertThat(result.conflictingSeatId()).isEqualTo(seat2);
        verify(redis).execute(compareAndDelete, List.of(RedisKeys.seatLock(eventId, seat1)), "s1");
        // Never attempted the seat after the conflict.
        verify(valueOps, never()).setIfAbsent(RedisKeys.seatLock(eventId, seat3), "s1", TTL);
    }

    @Test
    void treatsSeatAlreadyHeldBySameSessionAsOwnedAndRefreshesTtl() {
        String key = RedisKeys.seatLock(eventId, seat1);
        when(valueOps.setIfAbsent(key, "s1", TTL)).thenReturn(false);
        when(valueOps.get(key)).thenReturn("s1");

        SeatLockService.AcquireResult result = service.acquireAll(eventId, List.of(seat1), "s1", TTL);

        assertThat(result.success()).isTrue();
        assertThat(result.alreadyOwned()).containsExactly(seat1);
        verify(redis).expire(key, TTL);
    }

    @Test
    void retriesWhenLockExpiresBetweenSetNxAndGet() {
        String key = RedisKeys.seatLock(eventId, seat1);
        when(valueOps.setIfAbsent(key, "s1", TTL)).thenReturn(false, true);
        when(valueOps.get(key)).thenReturn(null);

        SeatLockService.AcquireResult result = service.acquireAll(eventId, List.of(seat1), "s1", TTL);

        assertThat(result.success()).isTrue();
        assertThat(result.acquired()).containsExactly(seat1);
    }

    @Test
    void releaseOnlyReportsLocksActuallyDeleted() {
        when(redis.execute(compareAndDelete, List.of(RedisKeys.seatLock(eventId, seat1)), "s1")).thenReturn(1L);
        when(redis.execute(compareAndDelete, List.of(RedisKeys.seatLock(eventId, seat2)), "s1")).thenReturn(0L);

        assertThat(service.releaseAll(eventId, List.of(seat1, seat2), "s1")).containsExactly(seat1);
    }
}
