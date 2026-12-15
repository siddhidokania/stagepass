package com.stagepass.controller;

import com.stagepass.dto.SeatHoldRequest;
import com.stagepass.dto.SeatHoldResponse;
import com.stagepass.dto.SeatReleaseResponse;
import com.stagepass.service.SeatHoldService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/events/{eventId}/seats")
@RequiredArgsConstructor
@Tag(name = "Seat holds", description = "Redis SET NX EX seat locks with a 5-minute TTL")
public class SeatHoldController {

    private final SeatHoldService seatHoldService;

    @PostMapping("/hold")
    @Operation(summary = "Atomically hold seats (all-or-nothing)")
    @ApiResponse(responseCode = "200", description = "All seats held")
    @ApiResponse(responseCode = "409", description = "A seat is held by another session or already booked")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded (20 hold requests/minute per IP or session)")
    public SeatHoldResponse hold(@PathVariable UUID eventId, @Valid @RequestBody SeatHoldRequest request) {
        return seatHoldService.hold(eventId, request);
    }

    @PostMapping("/release")
    @Operation(summary = "Release seats held by this session")
    public SeatReleaseResponse release(@PathVariable UUID eventId, @Valid @RequestBody SeatHoldRequest request) {
        return seatHoldService.release(eventId, request);
    }
}
