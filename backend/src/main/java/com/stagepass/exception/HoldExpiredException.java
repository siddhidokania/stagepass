package com.stagepass.exception;

import lombok.Getter;

import java.util.List;
import java.util.UUID;

/** 409: the caller's Redis hold expired or belongs to someone else at confirmation time. */
@Getter
public class HoldExpiredException extends RuntimeException {

    public static final String MESSAGE = "Seat hold expired. Please reselect seats.";

    private final List<UUID> invalidSeatIds;

    public HoldExpiredException(List<UUID> invalidSeatIds) {
        super(MESSAGE);
        this.invalidSeatIds = List.copyOf(invalidSeatIds);
    }
}
