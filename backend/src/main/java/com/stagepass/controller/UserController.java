package com.stagepass.controller;

import com.stagepass.dto.ChangePasswordRequest;
import com.stagepass.dto.UpdateProfileRequest;
import com.stagepass.dto.UserProfile;
import com.stagepass.security.AuthenticatedUser;
import com.stagepass.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Account", description = "The signed-in user's profile")
public class UserController {

    private final UserService userService;

    @GetMapping
    @Operation(summary = "Get my profile")
    public UserProfile me(@AuthenticationPrincipal AuthenticatedUser user) {
        return userService.profile(user.id());
    }

    @PutMapping
    @Operation(summary = "Update my name and phone number")
    public UserProfile update(@AuthenticationPrincipal AuthenticatedUser user,
                              @Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateProfile(user.id(), request);
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Change my password")
    public void changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                               @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(user.id(), request);
    }
}
