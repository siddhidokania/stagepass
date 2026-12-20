package com.stagepass.dto;

import com.stagepass.model.EventCategory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record EventSummaryResponse(
        UUID id,
        String title,
        String venue,
        String city,
        EventCategory category,
        Instant eventDate,
        String description,
        String bannerGradient,
        long totalSeats,
        long availableSeats,
        long heldSeats,
        long bookedSeats,
        BigDecimal startingPrice,
        /** How many accounts saved this event to their wishlist. */
        long interestedCount
) {
}
