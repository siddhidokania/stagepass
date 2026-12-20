package com.stagepass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record BookingConfirmRequest(
        @NotNull(message = "eventId is required")
        UUID eventId,

        @NotEmpty(message = "seatIds must contain at least one seat")
        @Size(max = 50, message = "seatIds may contain at most 50 seats")
        List<@NotNull UUID> seatIds,

        @NotBlank(message = "sessionId is required")
        @Size(max = 100)
        String sessionId,

        /** Ignored: the ticket holder is the signed-in account. Kept so older clients still validate. */
        @Size(max = 120, message = "userName must be at most 120 characters")
        String userName,

        /** Ignored: the ticket holder is the signed-in account. Kept so older clients still validate. */
        @Size(max = 255)
        String userEmail,

        /** Optional offer code, e.g. FIRST50. */
        @Size(max = 30, message = "couponCode must be at most 30 characters")
        String couponCode
) {

    /** Older clients that don't send a coupon. */
    public BookingConfirmRequest(UUID eventId, List<UUID> seatIds, String sessionId, String userName, String userEmail) {
        this(eventId, seatIds, sessionId, userName, userEmail, null);
    }
}
