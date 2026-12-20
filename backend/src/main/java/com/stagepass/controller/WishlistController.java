package com.stagepass.controller;

import com.stagepass.dto.EventSummaryResponse;
import com.stagepass.security.AuthenticatedUser;
import com.stagepass.service.WishlistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * PUT and DELETE are used (rather than POST) because both are idempotent in HTTP: sending the same request twice
 * leaves the wishlist in the same state as sending it once.
 */
@RestController
@RequestMapping("/api/users/me/wishlist")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Wishlist", description = "Events the signed-in user marked as Interested")
public class WishlistController {

    private final WishlistService wishlistService;

    @GetMapping
    @Operation(summary = "My saved events, newest first")
    public List<EventSummaryResponse> savedEvents(@AuthenticationPrincipal AuthenticatedUser user) {
        return wishlistService.savedEvents(user.id());
    }

    @GetMapping("/ids")
    @Operation(summary = "Just the IDs of my saved events (used to fill in the heart icons)")
    public List<UUID> savedEventIds(@AuthenticationPrincipal AuthenticatedUser user) {
        return wishlistService.savedEventIds(user.id());
    }

    @PutMapping("/{eventId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Save an event (does nothing if it is already saved)")
    public void save(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID eventId) {
        wishlistService.save(user.id(), eventId);
    }

    @DeleteMapping("/{eventId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove an event from my saved events (does nothing if it isn't saved)")
    public void remove(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID eventId) {
        wishlistService.remove(user.id(), eventId);
    }
}
