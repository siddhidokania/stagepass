package com.stagepass.dto;

import java.time.Instant;
import java.util.UUID;

public record UserProfile(
        UUID id,
        String fullName,
        String email,
        String phone,
        Instant memberSince
) {
}
