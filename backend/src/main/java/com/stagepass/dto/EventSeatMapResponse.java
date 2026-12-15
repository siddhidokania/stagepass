package com.stagepass.dto;

import java.time.Instant;
import java.util.List;

public record EventSeatMapResponse(
        EventSummaryResponse event,
        List<SeatView> seats,
        long holdTtlSeconds,
        Instant serverTime
) {
}
