package com.stagepass.dto;

import com.stagepass.model.SeatTier;

import java.math.BigDecimal;
import java.util.UUID;

public record BookedSeat(
        UUID id,
        String rowLabel,
        int seatNumber,
        SeatTier tier,
        BigDecimal price
) {
}
