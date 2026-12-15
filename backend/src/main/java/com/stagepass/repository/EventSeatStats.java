package com.stagepass.repository;

import java.math.BigDecimal;
import java.util.UUID;

/** Projection for per-event seat aggregates. */
public interface EventSeatStats {

    UUID getEventId();

    Long getTotalSeats();

    Long getAvailableSeats();

    BigDecimal getMinPrice();
}
