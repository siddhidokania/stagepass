package com.stagepass.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Payload broadcast on /topic/events/{eventId}/seats. */
public record SeatUpdateMessage(
        UUID eventId,
        List<SeatStatusUpdate> updates,
        Instant timestamp
) {
}
