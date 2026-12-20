package com.stagepass.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.config.StagePassProperties;
import com.stagepass.dto.BookedSeat;
import com.stagepass.dto.BookingConfirmRequest;
import com.stagepass.dto.BookingIntegrityReport;
import com.stagepass.dto.BookingOwner;
import com.stagepass.dto.BookingResponse;
import com.stagepass.dto.LiveSeatStatus;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.CouponException;
import com.stagepass.exception.HoldExpiredException;
import com.stagepass.exception.IdempotencyConflictException;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.exception.SeatConflictException;
import com.stagepass.model.Booking;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.notification.EmailService;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Orchestrates idempotent booking confirmation:
 * <ol>
 *   <li>Idempotency check (Redis cache, then the bookings table).</li>
 *   <li>Verify every Redis seat lock is owned by the caller's session.</li>
 *   <li>ACID transaction with JPA optimistic locking ({@link BookingTransactionService}).</li>
 *   <li>Release locks, cache the response for 24h, broadcast BOOKED.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingService {

    public static final String CURRENCY = "INR";
    /** Tickets can be cancelled until this long before the show starts. */
    public static final Duration CANCELLATION_CUTOFF = Duration.ofHours(2);
    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_\\-:.]{8,100}$");

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final SeatLockService seatLockService;
    private final SeatBroadcastService broadcastService;
    private final BookingTransactionService transactionService;
    private final BookingRepository bookingRepository;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;
    private final StagePassProperties properties;
    private final EmailService emailService;

    public ConfirmResult confirm(String idempotencyKey, BookingConfirmRequest request, BookingOwner owner) {
        String key = validateIdempotencyKey(idempotencyKey);
        List<UUID> seatIds = new ArrayList<>(new LinkedHashSet<>(request.seatIds()));

        // Step 1: idempotency check — Redis first, then the source of truth.
        Optional<BookingResponse> previous = findPreviousResult(key);
        if (previous.isPresent()) {
            return replay(previous.get(), request, seatIds, owner);
        }

        // Guard against two concurrent requests carrying the same key (e.g. a double-clicked pay button).
        String inFlightKey = RedisKeys.idempotencyLock(key);
        Boolean acquired = redis.opsForValue().setIfAbsent(inFlightKey, request.sessionId(),
                Duration.ofSeconds(properties.idempotency().inFlightLockSeconds()));
        if (!Boolean.TRUE.equals(acquired)) {
            Optional<BookingResponse> finished = findPreviousResult(key);
            if (finished.isPresent()) {
                return replay(finished.get(), request, seatIds, owner);
            }
            throw new IdempotencyConflictException(HttpStatus.CONFLICT,
                    "A request with this Idempotency-Key is already being processed. Retry shortly.");
        }

        try {
            Optional<BookingResponse> finished = findPreviousResult(key);
            if (finished.isPresent()) {
                return replay(finished.get(), request, seatIds, owner);
            }

            // Step 2: every seat must still be locked by this session in Redis.
            Map<UUID, String> owners = seatLockService.owners(request.eventId(), seatIds);
            List<UUID> invalid = seatIds.stream()
                    .filter(id -> !request.sessionId().equals(owners.get(id)))
                    .toList();
            if (!invalid.isEmpty()) {
                throw new HoldExpiredException(invalid);
            }

            // Step 3: ACID transaction with @Version optimistic locking.
            BookingTransactionService.BookingRecord record;
            try {
                record = transactionService.bookSeats(request.eventId(), seatIds, owner, key, request.couponCode());
            } catch (ObjectOptimisticLockingFailureException e) {
                log.info("Optimistic lock conflict booking seats {} on event {}", seatIds, request.eventId());
                throw new SeatConflictException("Seats were booked by another request. Please reselect seats.",
                        "CONCURRENT_UPDATE", seatIds);
            } catch (DataIntegrityViolationException e) {
                // Unique idempotency_key violation: another replica committed this key first.
                Optional<Booking> existing = bookingRepository.findByIdempotencyKey(key);
                if (existing.isPresent()) {
                    return replay(toResponse(existing.get()), request, seatIds, owner);
                }
                // uq_bookings_user_coupon: the same account used this code in a parallel checkout a moment ago.
                if (CouponService.normalize(request.couponCode()) != null) {
                    throw new CouponException("COUPON_ALREADY_USED",
                            "You've already used " + CouponService.normalize(request.couponCode()) + ".");
                }
                throw e;
            }

            BookingResponse response = toResponse(record.booking(), record.event(), record.seats());

            // Step 4: cleanup, cache, broadcast.
            seatLockService.releaseAll(request.eventId(), seatIds, request.sessionId());
            cacheResponse(key, response);
            broadcastService.broadcast(request.eventId(), seatIds, LiveSeatStatus.BOOKED, null);
            emailService.sendBookingConfirmed(response);
            log.info("Booking {} confirmed: {} seats on event {}", response.bookingReference(), seatIds.size(),
                    request.eventId());
            return new ConfirmResult(response, false);
        } finally {
            redis.delete(inFlightKey);
        }
    }

    /** A ticket is visible only to the account that booked it; anyone else gets 404, not a hint it exists. */
    public BookingResponse getForUser(String reference, UUID userId) {
        Booking booking = bookingRepository.findByBookingReference(normalizeReference(reference))
                .filter(b -> userId.equals(b.getUserId()))
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + reference));
        return toResponse(booking);
    }

    /** All of a user's bookings, newest first, with events and seats loaded in two queries. */
    public List<BookingResponse> listForUser(UUID userId) {
        List<Booking> bookings = bookingRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (bookings.isEmpty()) {
            return List.of();
        }
        Map<UUID, Event> events = new HashMap<>();
        eventRepository.findAllById(bookings.stream().map(Booking::getEventId).distinct().toList())
                .forEach(e -> events.put(e.getId(), e));
        Map<UUID, Seat> seats = new HashMap<>();
        seatRepository.findAllById(bookings.stream().flatMap(b -> b.getSeatIds().stream()).distinct().toList())
                .forEach(seat -> seats.put(seat.getId(), seat));
        return bookings.stream()
                .filter(b -> events.containsKey(b.getEventId()))
                .map(b -> toResponse(b, events.get(b.getEventId()), b.getSeatIds().stream()
                        .map(seats::get).filter(java.util.Objects::nonNull)
                        .sorted(Comparator.comparing(Seat::getRowLabel).thenComparing(Seat::getSeatNumber))
                        .toList()))
                .toList();
    }

    /**
     * Cancels the user's booking, then (after commit) drops its cached idempotent response and tells every open
     * seat map that the seats are on sale again.
     */
    public BookingResponse cancel(String reference, UUID userId) {
        BookingTransactionService.BookingRecord record;
        try {
            record = transactionService.cancel(normalizeReference(reference), userId, CANCELLATION_CUTOFF);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new SeatConflictException("The booking changed while cancelling. Please try again.",
                    "CONCURRENT_UPDATE", List.of());
        }
        Booking booking = record.booking();
        redis.delete(RedisKeys.idempotency(booking.getIdempotencyKey()));
        List<UUID> seatIds = record.seats().stream().map(Seat::getId).toList();
        broadcastService.broadcast(booking.getEventId(), seatIds, LiveSeatStatus.AVAILABLE, null);
        log.info("Booking {} cancelled; {} seats back on sale", booking.getBookingReference(), seatIds.size());
        BookingResponse response = toResponse(booking, record.event(), record.seats());
        emailService.sendBookingCancelled(response);
        return response;
    }

    private static String normalizeReference(String reference) {
        return reference.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /** Consistency audit used by the load test to prove zero double bookings. */
    public BookingIntegrityReport integrityReport(UUID eventId) {
        if (!eventRepository.existsById(eventId)) {
            throw new ResourceNotFoundException("Event not found: " + eventId);
        }
        List<Booking> bookings = bookingRepository.findByEventIdAndStatus(eventId, BookingStatus.CONFIRMED);
        Map<UUID, Integer> references = new HashMap<>();
        bookings.forEach(b -> b.getSeatIds().forEach(id -> references.merge(id, 1, Integer::sum)));

        List<UUID> doubleBooked = references.entrySet().stream()
                .filter(e -> e.getValue() > 1).map(Map.Entry::getKey).toList();
        List<Seat> bookedSeats = seatRepository.findByEventIdAndStatus(eventId, SeatStatus.BOOKED);
        List<UUID> orphaned = bookedSeats.stream().map(Seat::getId).filter(id -> !references.containsKey(id)).toList();

        boolean consistent = doubleBooked.isEmpty() && orphaned.isEmpty() && bookedSeats.size() == references.size();
        return new BookingIntegrityReport(eventId, bookings.size(), bookedSeats.size(), references.size(),
                doubleBooked, orphaned, consistent);
    }

    private Optional<BookingResponse> findPreviousResult(String key) {
        String cached = redis.opsForValue().get(RedisKeys.idempotency(key));
        if (cached != null) {
            try {
                return Optional.of(objectMapper.readValue(cached, BookingResponse.class));
            } catch (JsonProcessingException e) {
                log.warn("Discarding unreadable idempotency cache entry for key {}", key);
                redis.delete(RedisKeys.idempotency(key));
            }
        }
        return bookingRepository.findByIdempotencyKey(key).map(booking -> {
            BookingResponse response = toResponse(booking);
            cacheResponse(key, response);
            return response;
        });
    }

    private ConfirmResult replay(BookingResponse previous, BookingConfirmRequest request, List<UUID> seatIds,
                                 BookingOwner owner) {
        Set<UUID> previousSeats = new HashSet<>(previous.seats().stream().map(BookedSeat::id).toList());
        if (!previous.eventId().equals(request.eventId()) || !previousSeats.equals(new HashSet<>(seatIds))
                || !owner.email().equalsIgnoreCase(previous.userEmail())
                || !java.util.Objects.equals(CouponService.normalize(previous.couponCode()),
                        CouponService.normalize(request.couponCode()))) {
            throw new IdempotencyConflictException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Idempotency-Key was already used for a different booking request");
        }
        return new ConfirmResult(previous, true);
    }

    private void cacheResponse(String key, BookingResponse response) {
        try {
            redis.opsForValue().set(RedisKeys.idempotency(key), objectMapper.writeValueAsString(response),
                    Duration.ofHours(properties.idempotency().ttlHours()));
        } catch (JsonProcessingException | RuntimeException e) {
            // The bookings table remains the source of truth for idempotency, so a cache miss is safe.
            log.warn("Could not cache idempotent response for key {}: {}", key, e.getMessage());
        }
    }

    private static String validateIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BadRequestException("Required header 'Idempotency-Key' is missing");
        }
        String trimmed = key.trim();
        if (!IDEMPOTENCY_KEY_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException(
                    "Idempotency-Key must be 8-100 characters of letters, digits, '-', '_', ':' or '.' (a UUID is recommended)");
        }
        return trimmed;
    }

    private BookingResponse toResponse(Booking booking) {
        Event event = eventRepository.findById(booking.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + booking.getEventId()));
        List<Seat> seats = seatRepository.findAllById(booking.getSeatIds()).stream()
                .sorted(Comparator.comparing(Seat::getRowLabel).thenComparing(Seat::getSeatNumber))
                .toList();
        return toResponse(booking, event, seats);
    }

    static BookingResponse toResponse(Booking booking, Event event, List<Seat> seats) {
        List<BookedSeat> bookedSeats = seats.stream()
                .map(s -> new BookedSeat(s.getId(), s.getRowLabel(), s.getSeatNumber(), s.getTier(), s.getPrice()))
                .toList();
        return new BookingResponse(booking.getId(), booking.getBookingReference(), booking.getStatus(),
                event.getId(), event.getTitle(), event.getVenue(), event.getEventDate(), event.getBannerGradient(),
                bookedSeats,
                booking.getSubtotalAmount() != null ? booking.getSubtotalAmount() : booking.getTotalAmount(),
                booking.getDiscountAmount() != null ? booking.getDiscountAmount() : java.math.BigDecimal.ZERO,
                booking.getCouponCode(), booking.getTotalAmount(), CURRENCY, booking.getUserName(), booking.getUserEmail(),
                booking.getCreatedAt(), booking.getCancelledAt(),
                booking.getStatus() == BookingStatus.CONFIRMED
                        && event.getEventDate().isAfter(Instant.now().plus(CANCELLATION_CUTOFF)));
    }

    public record ConfirmResult(BookingResponse booking, boolean replayed) {
    }
}
