package com.stagepass.service;

import com.stagepass.dto.CouponPreviewRequest;
import com.stagepass.dto.CouponPreviewResponse;
import com.stagepass.dto.CouponResponse;
import com.stagepass.exception.CouponException;
import com.stagepass.exception.ResourceNotFoundException;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.Coupon;
import com.stagepass.model.Seat;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.CouponRepository;
import com.stagepass.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Offer codes. There are two steps, on purpose:
 * <ol>
 *   <li>{@link #preview} only <em>checks</em> a code, so the checkout screen can show the new total. It changes nothing.</li>
 *   <li>{@link #redeem} runs inside the booking transaction and actually uses the code up. If anything else in the
 *       booking fails, the transaction rolls back and the use is given back automatically.</li>
 * </ol>
 * The rules are checked again in step 2 because things can change between the two (the code could run out).
 */
@Service
@RequiredArgsConstructor
public class CouponService {

    private static final Locale EN_IN = Locale.forLanguageTag("en-IN");

    private final CouponRepository couponRepository;
    private final BookingRepository bookingRepository;
    private final SeatRepository seatRepository;
    private final Clock clock;

    /** Offers that can be used right now, for the checkout screen. */
    @Transactional(readOnly = true)
    public List<CouponResponse> available() {
        return couponRepository.findAvailable(Instant.now(clock)).stream()
                .map(c -> new CouponResponse(c.getCode(), c.getDescription(), c.getDiscountType(), c.getDiscountValue(),
                        c.getMaxDiscount(), c.getMinOrderAmount(), c.isFirstBookingOnly(), c.getValidUntil(),
                        c.getUsageLimit() == null ? null : Math.max(0, c.getUsageLimit() - c.getUsedCount())))
                .toList();
    }

    @Transactional(readOnly = true)
    public CouponPreviewResponse preview(UUID userId, CouponPreviewRequest request) {
        List<UUID> seatIds = List.copyOf(new LinkedHashSet<>(request.seatIds()));
        List<Seat> seats = seatRepository.findByEventIdAndIdIn(request.eventId(), seatIds);
        if (seats.size() != seatIds.size()) {
            throw new ResourceNotFoundException("Some of these seats don't belong to this event");
        }
        BigDecimal subtotal = seats.stream().map(Seat::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        Coupon coupon = checkUsable(request.code(), subtotal, userId);
        BigDecimal discount = discountFor(coupon, subtotal);
        return new CouponPreviewResponse(coupon.getCode(), coupon.getDescription(), subtotal, discount,
                subtotal.subtract(discount));
    }

    /**
     * Uses one redemption of the code for an order worth {@code subtotal}. Must be called inside the booking
     * transaction (it joins it), so a later failure rolls the redemption back too.
     */
    @Transactional
    public Redemption redeem(String code, BigDecimal subtotal, UUID userId) {
        Coupon coupon = checkUsable(code, subtotal, userId);
        if (couponRepository.redeem(coupon.getId(), Instant.now(clock)) == 0) {
            throw new CouponException("COUPON_EXHAUSTED", "Sorry, " + coupon.getCode() + " has just run out.");
        }
        return new Redemption(coupon.getCode(), discountFor(coupon, subtotal));
    }

    /** Gives a use back after a booking with this code is cancelled. */
    @Transactional
    public void release(String code) {
        couponRepository.release(code);
    }

    /** Looks the code up and checks every rule, throwing a friendly {@link CouponException} on the first one broken. */
    Coupon checkUsable(String rawCode, BigDecimal subtotal, UUID userId) {
        String code = normalize(rawCode);
        if (code == null) {
            throw new CouponException("COUPON_NOT_FOUND", "Please enter a coupon code.");
        }
        Coupon coupon = couponRepository.findByCode(code)
                .orElseThrow(() -> new CouponException("COUPON_NOT_FOUND", code + " isn't a valid code."));
        Instant now = Instant.now(clock);
        if (!coupon.isActive() || now.isBefore(coupon.getValidFrom()) || !now.isBefore(coupon.getValidUntil())) {
            throw new CouponException("COUPON_EXPIRED", code + " has expired.");
        }
        if (coupon.getUsageLimit() != null && coupon.getUsedCount() >= coupon.getUsageLimit()) {
            throw new CouponException("COUPON_EXHAUSTED", "Sorry, " + code + " has run out.");
        }
        if (subtotal.compareTo(coupon.getMinOrderAmount()) < 0) {
            throw new CouponException("MIN_ORDER_NOT_MET", code + " needs an order of at least "
                    + rupees(coupon.getMinOrderAmount()) + ". Add " + rupees(coupon.getMinOrderAmount().subtract(subtotal))
                    + " more.");
        }
        if (bookingRepository.existsByUserIdAndCouponCodeAndStatus(userId, code, BookingStatus.CONFIRMED)) {
            throw new CouponException("COUPON_ALREADY_USED", "You've already used " + code + ".");
        }
        if (coupon.isFirstBookingOnly() && bookingRepository.existsByUserIdAndStatus(userId, BookingStatus.CONFIRMED)) {
            throw new CouponException("FIRST_BOOKING_ONLY", code + " is only for your first booking.");
        }
        return coupon;
    }

    /**
     * The money maths, kept in one pure function so it is easy to unit test.
     * Percent: subtotal × value / 100, capped at max_discount. Flat: the value itself. Never more than the subtotal.
     * Rounded to whole rupees (half up), like the prices shown in the app.
     */
    public static BigDecimal discountFor(Coupon coupon, BigDecimal subtotal) {
        BigDecimal discount = switch (coupon.getDiscountType()) {
            case PERCENT -> subtotal.multiply(coupon.getDiscountValue()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            case FLAT -> coupon.getDiscountValue();
        };
        if (coupon.getMaxDiscount() != null) {
            discount = discount.min(coupon.getMaxDiscount());
        }
        return discount.min(subtotal).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /** Codes are case-insensitive: " first50 " and "FIRST50" are the same code. Blank means no code. */
    public static String normalize(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static String rupees(BigDecimal amount) {
        NumberFormat format = NumberFormat.getCurrencyInstance(EN_IN);
        format.setMaximumFractionDigits(0);
        return format.format(amount);
    }

    public record Redemption(String code, BigDecimal discount) {
    }
}
