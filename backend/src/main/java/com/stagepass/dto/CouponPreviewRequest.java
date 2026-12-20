package com.stagepass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** "What would this code save me on these seats?" Seat prices are looked up on the server, never trusted from the client. */
public record CouponPreviewRequest(
        @NotBlank(message = "code is required")
        @Size(max = 30, message = "code must be at most 30 characters")
        String code,

        @NotNull(message = "eventId is required")
        UUID eventId,

        @NotEmpty(message = "seatIds must contain at least one seat")
        @Size(max = 50)
        List<@NotNull UUID> seatIds
) {
}
