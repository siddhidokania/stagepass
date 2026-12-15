package com.stagepass.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @NotBlank(message = "fullName is required")
        @Size(min = 2, max = 120, message = "fullName must be 2-120 characters")
        String fullName,

        @NotBlank(message = "email is required")
        @Email(message = "email must be a valid email address")
        @Size(max = 255)
        String email,

        @NotBlank(message = "password is required")
        @Size(min = 8, max = 72, message = "password must be 8-72 characters")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "password must contain a letter and a number")
        String password,

        @Pattern(regexp = "^$|^\\+?[0-9 ()-]{7,20}$", message = "phone must be a valid phone number")
        String phone
) {
}
