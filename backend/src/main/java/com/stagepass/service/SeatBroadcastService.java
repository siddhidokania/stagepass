package com.stagepass.service;

import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.dto.SeatStatusUpdate;
import com.stagepass.dto.SeatUpdateMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Pushes seat state changes to every subscriber of /topic/events/{eventId}/seats. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeatBroadcastService {

    private final SimpMessagingTemplate messagingTemplate;
    private final Clock clock;

    public static String topic(UUID eventId) {
        return "/topic/events/" + eventId + "/seats";
    }

    public void broadcast(UUID eventId, Collection<UUID> seatIds, LiveSeatStatus status, Instant expiresAt) {
        if (seatIds.isEmpty()) {
            return;
        }
        List<SeatStatusUpdate> updates = seatIds.stream()
                .map(id -> new SeatStatusUpdate(id, status, status == LiveSeatStatus.HELD ? expiresAt : null))
                .toList();
        broadcast(eventId, updates);
    }

    public void broadcast(UUID eventId, List<SeatStatusUpdate> updates) {
        try {
            messagingTemplate.convertAndSend(topic(eventId), new SeatUpdateMessage(eventId, updates, Instant.now(clock)));
        } catch (RuntimeException e) {
            // Broadcasting is best-effort: clients fall back to polling, so never fail the business operation.
            log.warn("Failed to broadcast seat updates for event {}: {}", eventId, e.getMessage());
        }
    }
}
