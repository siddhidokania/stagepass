package com.stagepass.repository;

import com.stagepass.model.Booking;
import com.stagepass.model.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    Optional<Booking> findByIdempotencyKey(String idempotencyKey);

    Optional<Booking> findByBookingReference(String bookingReference);

    boolean existsByBookingReference(String bookingReference);

    List<Booking> findByEventIdAndStatus(UUID eventId, BookingStatus status);

    List<Booking> findByUserIdOrderByCreatedAtDesc(UUID userId);

    boolean existsByUserIdAndStatus(UUID userId, BookingStatus status);

    boolean existsByUserIdAndCouponCodeAndStatus(UUID userId, String couponCode, BookingStatus status);

    /** SELECT ... FOR UPDATE: serialises concurrent cancellations of the same booking. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.bookingReference = :reference")
    Optional<Booking> findByReferenceForUpdate(String reference);
}
