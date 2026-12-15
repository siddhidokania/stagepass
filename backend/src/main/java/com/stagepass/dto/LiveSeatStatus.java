package com.stagepass.dto;

/** Seat status as seen by clients: HELD is derived from Redis lock keys. */
public enum LiveSeatStatus {
    AVAILABLE,
    HELD,
    BOOKED
}
