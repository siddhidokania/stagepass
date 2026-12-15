package com.stagepass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @NotBlank(message = "fullName is required")
        @Size(min = 2, max = 120, message = "fullName must be 2-120 characters")
        String fullName,

        @Pattern(regexp = "^$|^\\+?[0-9 ()-]{7,20}$", message = "phone must be a valid phone number")
        String phone
) {
}
