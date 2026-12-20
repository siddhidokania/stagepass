package com.stagepass.dto;

import com.stagepass.model.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BookingResponse(
        UUID bookingId,
        String bookingReference,
        BookingStatus status,
        UUID eventId,
        String eventTitle,
        String venue,
        Instant eventDate,
        String bannerGradient,
        List<BookedSeat> seats,
        BigDecimal subtotalAmount,
        BigDecimal discountAmount,
        String couponCode,
        BigDecimal totalAmount,
        String currency,
        String userName,
        String userEmail,
        Instant createdAt,
        Instant cancelledAt,
        boolean cancellable
) {
}
