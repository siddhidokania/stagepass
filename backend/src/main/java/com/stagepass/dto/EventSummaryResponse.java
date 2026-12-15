package com.stagepass.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record EventSummaryResponse(
        UUID id,
        String title,
        String venue,
        Instant eventDate,
        String description,
        String bannerGradient,
        long totalSeats,
        long availableSeats,
        long heldSeats,
        long bookedSeats,
        BigDecimal startingPrice
) {
}
