package com.stagepass.exception;

import lombok.Getter;

import java.util.List;
import java.util.UUID;

/** 409: one or more seats are held by another session or already booked. */
@Getter
public class SeatConflictException extends RuntimeException {

    private final List<UUID> conflictingSeatIds;
    private final String reason;

    public SeatConflictException(String message, String reason, List<UUID> conflictingSeatIds) {
        super(message);
        this.reason = reason;
        this.conflictingSeatIds = List.copyOf(conflictingSeatIds);
    }
}
