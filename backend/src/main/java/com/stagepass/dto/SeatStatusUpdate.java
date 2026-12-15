package com.stagepass.dto;

import java.time.Instant;
import java.util.UUID;

public record SeatStatusUpdate(
        UUID seatId,
        LiveSeatStatus status,
        Instant expiresAt
) {
}
