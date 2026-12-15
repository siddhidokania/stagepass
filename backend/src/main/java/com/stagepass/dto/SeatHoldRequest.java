package com.stagepass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record SeatHoldRequest(
        @NotEmpty(message = "seatIds must contain at least one seat")
        @Size(max = 50, message = "seatIds may contain at most 50 seats")
        List<@NotNull UUID> seatIds,

        @NotBlank(message = "sessionId is required")
        @Size(max = 100, message = "sessionId must be at most 100 characters")
        String sessionId
) {
}
