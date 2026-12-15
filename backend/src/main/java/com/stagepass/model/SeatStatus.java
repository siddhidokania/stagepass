package com.stagepass.model;

/**
 * Durable seat state stored in PostgreSQL. The transient HELD state lives only in Redis
 * (seat_lock:{eventId}:{seatId} keys with a TTL), so expired holds never need DB cleanup.
 */
public enum SeatStatus {
    AVAILABLE,
    BOOKED
}
