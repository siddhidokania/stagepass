package com.stagepass.service;

import com.stagepass.config.StagePassProperties;
import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.dto.SeatHoldRequest;
import com.stagepass.dto.SeatHoldResponse;
import com.stagepass.dto.SeatReleaseResponse;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.exception.SeatConflictException;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SeatHoldService {

    private final EventService eventService;
    private final SeatRepository seatRepository;
    private final SeatLockService seatLockService;
    private final SeatBroadcastService broadcastService;
    private final StagePassProperties properties;
    private final Clock clock;

    public SeatHoldResponse hold(UUID eventId, SeatHoldRequest request) {
        eventService.requireEvent(eventId);
        List<UUID> seatIds = distinct(request.seatIds());
        int max = properties.hold().maxSeatsPerRequest();
        if (seatIds.size() > max) {
            throw new BadRequestException("You can hold at most " + max + " seats per request");
        }

        // 1. Validate every seat exists for this event and is AVAILABLE in PostgreSQL.
        List<Seat> seats = loadSeats(eventId, seatIds);
        List<UUID> booked = seats.stream().filter(s -> s.getStatus() == SeatStatus.BOOKED).map(Seat::getId).toList();
        if (!booked.isEmpty()) {
            throw new SeatConflictException("One or more seats are already booked", "ALREADY_BOOKED", booked);
        }

        // 2. All-or-nothing Redis SET NX EX for every seat.
        Duration ttl = Duration.ofSeconds(properties.hold().ttlSeconds());
        SeatLockService.AcquireResult result = seatLockService.acquireAll(eventId, seatIds, request.sessionId(), ttl);
        if (!result.success()) {
            List<UUID> conflicts = conflictingSeats(eventId, seatIds, request.sessionId(), result.conflictingSeatId());
            throw new SeatConflictException("One or more seats are currently held by another user",
                    "HELD_BY_ANOTHER_SESSION", conflicts);
        }

        // 3. Close the race with a booking that committed between step 1 and step 2.
        List<UUID> bookedMeanwhile = loadSeats(eventId, seatIds).stream()
                .filter(s -> s.getStatus() == SeatStatus.BOOKED).map(Seat::getId).toList();
        if (!bookedMeanwhile.isEmpty()) {
            seatLockService.releaseAll(eventId, result.acquired(), request.sessionId());
            throw new SeatConflictException("One or more seats were just booked", "ALREADY_BOOKED", bookedMeanwhile);
        }

        Instant expiresAt = Instant.now(clock).plus(ttl);
        broadcastService.broadcast(eventId, seatIds, LiveSeatStatus.HELD, expiresAt);
        log.debug("Session {} holds {} seats on event {} until {}", request.sessionId(), seatIds.size(), eventId, expiresAt);
        return new SeatHoldResponse(seatIds, ttl.toSeconds(), expiresAt);
    }

    public SeatReleaseResponse release(UUID eventId, SeatHoldRequest request) {
        eventService.requireEvent(eventId);
        List<UUID> seatIds = distinct(request.seatIds());
        List<UUID> released = seatLockService.releaseAll(eventId, seatIds, request.sessionId());
        List<UUID> notHeld = seatIds.stream().filter(id -> !released.contains(id)).toList();
        broadcastService.broadcast(eventId, released, LiveSeatStatus.AVAILABLE, null);
        return new SeatReleaseResponse(released, notHeld);
    }

    private List<Seat> loadSeats(UUID eventId, List<UUID> seatIds) {
        List<Seat> seats = seatRepository.findByEventIdAndIdIn(eventId, seatIds);
        if (seats.size() != seatIds.size()) {
            Set<UUID> found = seats.stream().map(Seat::getId).collect(Collectors.toSet());
            List<UUID> missing = seatIds.stream().filter(id -> !found.contains(id)).toList();
            throw new ResourceNotFoundException("Seats not found for event " + eventId + ": " + missing);
        }
        return seats;
    }

    /** Best-effort list of every requested seat currently held by someone else, for a helpful 409 body. */
    private List<UUID> conflictingSeats(UUID eventId, List<UUID> seatIds, String sessionId, UUID firstConflict) {
        Map<UUID, String> owners = seatLockService.owners(eventId, seatIds);
        List<UUID> conflicts = new ArrayList<>();
        owners.forEach((seatId, owner) -> {
            if (owner != null && !owner.equals(sessionId)) {
                conflicts.add(seatId);
            }
        });
        if (conflicts.isEmpty() && firstConflict != null) {
            conflicts.add(firstConflict);
        }
        return conflicts;
    }

    private static List<UUID> distinct(List<UUID> ids) {
        return new ArrayList<>(new LinkedHashSet<>(ids));
    }
}
