package com.stagepass.dto;

import java.util.UUID;

/** The signed-in account a booking is made for. */
public record BookingOwner(UUID userId, String fullName, String email) {
}
