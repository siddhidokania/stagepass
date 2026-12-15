package com.stagepass.service;

import com.stagepass.config.StagePassProperties;
import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.SeatRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Listens for Redis key-expiry events ({@code notify-keyspace-events Ex}) so that when a 5-minute hold lapses,
 * every connected client immediately sees the seat become AVAILABLE again — no DB cleanup job required.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HoldExpiryListener implements MessageListener {

    private final RedisMessageListenerContainer container;
    private final StringRedisTemplate redis;
    private final SeatRepository seatRepository;
    private final SeatBroadcastService broadcastService;
    private final StagePassProperties properties;

    @PostConstruct
    void register() {
        if (!properties.redis().keyspaceNotificationsEnabled()) {
            log.info("Redis keyspace notifications disabled; clients rely on expiresAt + polling for expired holds");
            return;
        }
        try {
            redis.execute((RedisCallback<Object>) connection -> {
                connection.serverCommands().setConfig("notify-keyspace-events", "Ex");
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Could not enable Redis keyspace notifications via CONFIG SET ({}). "
                    + "Start Redis with --notify-keyspace-events Ex to get instant expiry broadcasts.", e.getMessage());
        }
        container.addMessageListener(this, new PatternTopic("__keyevent@*__:expired"));
        log.info("Subscribed to Redis key-expiry events for seat holds");
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String key = new String(message.getBody(), StandardCharsets.UTF_8);
        RedisKeys.parseSeatLock(key).ifPresent(lock -> {
            try {
                LiveSeatStatus status = seatRepository.findById(lock.seatId())
                        .map(seat -> seat.getStatus() == SeatStatus.BOOKED ? LiveSeatStatus.BOOKED : LiveSeatStatus.AVAILABLE)
                        .orElse(null);
                if (status != null) {
                    broadcastService.broadcast(lock.eventId(), List.of(lock.seatId()), status, null);
                }
            } catch (RuntimeException e) {
                log.warn("Failed to process expiry for {}: {}", key, e.getMessage());
            }
        });
    }
}
