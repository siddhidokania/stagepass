package com.stagepass.service;

import com.stagepass.dto.BookingOwner;
import com.stagepass.exception.ConflictException;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.exception.SeatConflictException;
import com.stagepass.model.Booking;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.Event;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.EventRepository;
import com.stagepass.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The ACID part of a booking. Lives in its own bean so that {@code @Transactional} is applied through the Spring
 * proxy when called from {@link BookingService}.
 */
@Service
@RequiredArgsConstructor
public class BookingTransactionService {

    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;
    private final EventRepository eventRepository;
    private final BookingReferenceGenerator referenceGenerator;
    private final CouponService couponService;
    private final Clock clock;

    /**
     * Marks the seats BOOKED and inserts the booking in a single transaction.
     * <p>
     * Each seat UPDATE is issued as {@code UPDATE seats SET status='BOOKED', version=v+1 WHERE id=? AND version=v}.
     * If a concurrent transaction already changed any of these rows, the update count is 0, Hibernate throws an
     * optimistic lock failure and the whole transaction (including the booking insert) rolls back.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingRecord bookSeats(UUID eventId, List<UUID> seatIds, BookingOwner owner, String idempotencyKey,
                                   String couponCode) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));

        List<Seat> seats = seatRepository.findByEventIdAndIdIn(eventId, seatIds);
        if (seats.size() != seatIds.size()) {
            Set<UUID> found = seats.stream().map(Seat::getId).collect(Collectors.toSet());
            List<UUID> missing = seatIds.stream().filter(id -> !found.contains(id)).toList();
            throw new ResourceNotFoundException("Seats not found for event " + eventId + ": " + missing);
        }

        List<UUID> alreadyBooked = seats.stream().filter(s -> s.getStatus() == SeatStatus.BOOKED).map(Seat::getId).toList();
        if (!alreadyBooked.isEmpty()) {
            throw new SeatConflictException("One or more seats are already booked", "ALREADY_BOOKED", alreadyBooked);
        }

        seats.forEach(seat -> seat.setStatus(SeatStatus.BOOKED));
        // Flush now so a version conflict surfaces here rather than at commit time.
        seatRepository.saveAllAndFlush(seats);

        BigDecimal subtotal = seats.stream().map(Seat::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);

        // Use the coupon up inside this same transaction: if anything below fails, the use is rolled back too.
        BigDecimal discount = BigDecimal.ZERO;
        String appliedCode = null;
        if (CouponService.normalize(couponCode) != null) {
            CouponService.Redemption redemption = couponService.redeem(couponCode, subtotal, owner.userId());
            discount = redemption.discount();
            appliedCode = redemption.code();
        }
        List<Seat> ordered = seats.stream()
                .sorted(Comparator.comparing(Seat::getRowLabel).thenComparing(Seat::getSeatNumber))
                .toList();

        Booking booking = Booking.builder()
                .bookingReference(referenceGenerator.next())
                .eventId(eventId)
                .userId(owner.userId())
                .userName(owner.fullName().trim())
                .userEmail(owner.email().trim().toLowerCase())
                .seatIds(ordered.stream().map(Seat::getId).toList())
                .subtotalAmount(subtotal)
                .discountAmount(discount)
                .couponCode(appliedCode)
                .totalAmount(subtotal.subtract(discount))
                .status(BookingStatus.CONFIRMED)
                .idempotencyKey(idempotencyKey)
                .createdAt(Instant.now(clock))
                .build();
        bookingRepository.saveAndFlush(booking);

        return new BookingRecord(booking, event, ordered);
    }

    /**
     * Cancels a confirmed booking and returns its seats to sale, all in one transaction.
     * <p>
     * The booking row is locked with SELECT ... FOR UPDATE, so two concurrent cancel requests are serialised and
     * only the first one changes anything. Seats go back to AVAILABLE through the same {@code @Version} check used
     * for booking, so a seat can never be both released here and booked elsewhere from a stale read.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingRecord cancel(String reference, UUID userId, Duration cutoff) {
        Booking booking = bookingRepository.findByReferenceForUpdate(reference)
                .filter(b -> userId.equals(b.getUserId()))
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + reference));
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("This booking is already cancelled", "ALREADY_CANCELLED");
        }
        Event event = eventRepository.findById(booking.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + booking.getEventId()));
        Instant now = Instant.now(clock);
        if (!event.getEventDate().isAfter(now.plus(cutoff))) {
            throw new ConflictException("Cancellation closes " + cutoff.toHours() + " hours before the show starts",
                    "CANCELLATION_CLOSED");
        }

        List<Seat> seats = seatRepository.findAllById(booking.getSeatIds());
        seats.forEach(seat -> seat.setStatus(SeatStatus.AVAILABLE));
        seatRepository.saveAllAndFlush(seats);

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        bookingRepository.saveAndFlush(booking);
        if (booking.getCouponCode() != null) {
            couponService.release(booking.getCouponCode());
        }

        List<Seat> ordered = seats.stream()
                .sorted(Comparator.comparing(Seat::getRowLabel).thenComparing(Seat::getSeatNumber))
                .toList();
        return new BookingRecord(booking, event, ordered);
    }

    public record BookingRecord(Booking booking, Event event, List<Seat> seats) {
    }
}
