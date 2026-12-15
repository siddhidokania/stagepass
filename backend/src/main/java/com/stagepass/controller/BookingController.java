package com.stagepass.controller;

import com.stagepass.dto.BookingConfirmRequest;
import com.stagepass.dto.BookingResponse;
import com.stagepass.dto.BookingOwner;
import com.stagepass.model.AppUser;
import com.stagepass.security.AuthenticatedUser;
import com.stagepass.service.BookingService;
import com.stagepass.service.UserService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Bookings", description = "Idempotent checkout, my tickets and cancellation (sign-in required)")
public class BookingController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final BookingService bookingService;
    private final UserService userService;

    @PostMapping("/confirm")
    @Operation(summary = "Confirm a booking for seats held by this session")
    @ApiResponse(responseCode = "201", description = "Booking created")
    @ApiResponse(responseCode = "200", description = "Idempotent replay of a previously successful request")
    @ApiResponse(responseCode = "400", description = "Missing or invalid Idempotency-Key / request body")
    @ApiResponse(responseCode = "409", description = "Seat hold expired or seats booked concurrently")
    @ApiResponse(responseCode = "422", description = "Idempotency-Key reused with a different payload")
    public ResponseEntity<BookingResponse> confirm(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Unique key per checkout attempt (UUID)", required = true)
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody BookingConfirmRequest request) {
        AppUser account = userService.require(user.id());
        BookingOwner owner = new BookingOwner(account.getId(), account.getFullName(), account.getEmail());
        BookingService.ConfirmResult result = bookingService.confirm(idempotencyKey, request, owner);
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.booking());
    }

    @GetMapping("/me")
    @Operation(summary = "List my bookings, newest first")
    public List<BookingResponse> myBookings(@AuthenticationPrincipal AuthenticatedUser user) {
        return bookingService.listForUser(user.id());
    }

    @GetMapping("/{reference}")
    @Operation(summary = "Fetch one of my bookings / e-tickets by its reference, e.g. SP-8F3K9A")
    public BookingResponse getBooking(@AuthenticationPrincipal AuthenticatedUser user,
                                      @PathVariable String reference) {
        return bookingService.getForUser(reference, user.id());
    }

    @PostMapping("/{reference}/cancel")
    @Operation(summary = "Cancel one of my bookings and put its seats back on sale")
    @ApiResponse(responseCode = "200", description = "Booking cancelled")
    @ApiResponse(responseCode = "404", description = "No such booking on this account")
    @ApiResponse(responseCode = "409", description = "Already cancelled, or the cancellation window has closed")
    public BookingResponse cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String reference) {
        return bookingService.cancel(reference, user.id());
    }
}
