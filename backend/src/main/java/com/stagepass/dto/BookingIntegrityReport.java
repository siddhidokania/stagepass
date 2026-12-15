package com.stagepass.dto;

import java.util.List;
import java.util.UUID;

/**
 * Consistency check used by the k6 stress test: proves no seat is referenced by more than one
 * confirmed booking and that every booked seat is accounted for.
 */
public record BookingIntegrityReport(
        UUID eventId,
        long confirmedBookings,
        long seatsMarkedBooked,
        long seatsReferencedByBookings,
        List<UUID> doubleBookedSeatIds,
        List<UUID> bookedSeatsWithoutBooking,
        boolean consistent
) {
}
