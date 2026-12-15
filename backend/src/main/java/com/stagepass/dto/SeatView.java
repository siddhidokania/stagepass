package com.stagepass.dto;

import com.stagepass.model.SeatTier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Live view of a seat: merges the durable PostgreSQL status with the transient Redis hold.
 *
 * @param status     AVAILABLE, HELD or BOOKED
 * @param heldByYou  true when the hold belongs to the requesting sessionId
 * @param expiresAt  hold expiry (only for HELD seats)
 */
public record SeatView(
        UUID id,
        String rowLabel,
        int seatNumber,
        SeatTier tier,
        BigDecimal price,
        LiveSeatStatus status,
        boolean heldByYou,
        Instant expiresAt
) {
}
