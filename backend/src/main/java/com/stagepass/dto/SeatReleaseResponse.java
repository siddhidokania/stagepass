package com.stagepass.dto;

import java.util.List;
import java.util.UUID;

public record SeatReleaseResponse(
        List<UUID> releasedSeatIds,
        List<UUID> notHeldBySessionSeatIds
) {
}
