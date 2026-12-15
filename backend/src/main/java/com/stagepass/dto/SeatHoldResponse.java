package com.stagepass.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SeatHoldResponse(
        List<UUID> heldSeatIds,
        long expiresInSeconds,
        Instant expiresAt
) {
}
