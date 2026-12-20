package com.stagepass.service;

import com.stagepass.dto.CouponPreviewRequest;
import com.stagepass.dto.CouponPreviewResponse;
import com.stagepass.exception.CouponException;
import com.stagepass.model.BookingStatus;
import com.stagepass.model.Coupon;
import com.stagepass.model.DiscountType;
import com.stagepass.model.Seat;
import com.stagepass.model.SeatStatus;
import com.stagepass.repository.BookingRepository;
import com.stagepass.repository.CouponRepository;
import com.stagepass.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CouponServiceTest {

    private static final UUID USER = UUID.randomUUID();

    @Mock
    private CouponRepository couponRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private SeatRepository seatRepository;

    private CouponService service;

    @BeforeEach
    void setUp() {
        service = new CouponService(couponRepository, bookingRepository, seatRepository, TestFixtures.CLOCK);
    }

    // ----- discount maths -----------------------------------------------------------------------------------------

    @Test
    void percentDiscountIsCappedAtMaxDiscount() {
        Coupon fifty = coupon("FIRST50", DiscountType.PERCENT, "50", "500", "0");
        assertThat(CouponService.discountFor(fifty, money("800"))).isEqualByComparingTo("400");
        assertThat(CouponService.discountFor(fifty, money("4000"))).isEqualByComparingTo("500");
    }

    @Test
    void percentDiscountIsRoundedToWholeRupees() {
        Coupon fifteen = coupon("EARLYBIRD", DiscountType.PERCENT, "15", null, "0");
        // 15% of 2,390 = 358.50, rounded half up to 359.
        assertThat(CouponService.discountFor(fifteen, money("2390"))).isEqualByComparingTo("359");
    }

    @Test
    void flatDiscountNeverExceedsTheOrder() {
        Coupon flat = coupon("STAGE200", DiscountType.FLAT, "200", null, "0");
        assertThat(CouponService.discountFor(flat, money("1500"))).isEqualByComparingTo("200");
        assertThat(CouponService.discountFor(flat, money("150"))).isEqualByComparingTo("150");
    }

    @Test
    void codesAreCaseInsensitiveAndBlankMeansNone() {
        assertThat(CouponService.normalize("  first50 ")).isEqualTo("FIRST50");
        assertThat(CouponService.normalize("   ")).isNull();
        assertThat(CouponService.normalize(null)).isNull();
    }

    // ----- rules --------------------------------------------------------------------------------------------------

    @Test
    void unknownCodeIsRejected() {
        when(couponRepository.findByCode("NOPE")).thenReturn(Optional.empty());
        assertReason(() -> service.checkUsable("nope", money("1000"), USER), "COUPON_NOT_FOUND");
    }

    @Test
    void expiredOrInactiveCodeIsRejected() {
        Coupon expired = coupon("OLD", DiscountType.FLAT, "100", null, "0");
        expired.setValidUntil(TestFixtures.NOW.minusSeconds(1));
        when(couponRepository.findByCode("OLD")).thenReturn(Optional.of(expired));
        assertReason(() -> service.checkUsable("OLD", money("1000"), USER), "COUPON_EXPIRED");

        Coupon inactive = coupon("OFF", DiscountType.FLAT, "100", null, "0");
        inactive.setActive(false);
        when(couponRepository.findByCode("OFF")).thenReturn(Optional.of(inactive));
        assertReason(() -> service.checkUsable("OFF", money("1000"), USER), "COUPON_EXPIRED");
    }

    @Test
    void usedUpCodeIsRejected() {
        Coupon limited = coupon("EARLYBIRD", DiscountType.PERCENT, "15", null, "0");
        limited.setUsageLimit(100);
        limited.setUsedCount(100);
        when(couponRepository.findByCode("EARLYBIRD")).thenReturn(Optional.of(limited));
        assertReason(() -> service.checkUsable("EARLYBIRD", money("1000"), USER), "COUPON_EXHAUSTED");
    }

    @Test
    void minimumOrderMessageSaysHowMuchMoreToAdd() {
        Coupon flat = coupon("STAGE200", DiscountType.FLAT, "200", null, "1500");
        when(couponRepository.findByCode("STAGE200")).thenReturn(Optional.of(flat));
        assertThatThrownBy(() -> service.checkUsable("STAGE200", money("800"), USER))
                .isInstanceOf(CouponException.class)
                .hasMessageContaining("₹1,500")
                .hasMessageContaining("₹700")
                .extracting(e -> ((CouponException) e).getReason()).isEqualTo("MIN_ORDER_NOT_MET");
    }

    @Test
    void eachAccountCanUseACodeOnce() {
        when(couponRepository.findByCode("STAGE200")).thenReturn(Optional.of(coupon("STAGE200", DiscountType.FLAT, "200", null, "0")));
        when(bookingRepository.existsByUserIdAndCouponCodeAndStatus(USER, "STAGE200", BookingStatus.CONFIRMED)).thenReturn(true);
        assertReason(() -> service.checkUsable("STAGE200", money("2000"), USER), "COUPON_ALREADY_USED");
    }

    @Test
    void firstBookingOnlyCodeNeedsAnAccountWithNoBookings() {
        Coupon first = coupon("FIRST50", DiscountType.PERCENT, "50", "500", "0");
        first.setFirstBookingOnly(true);
        when(couponRepository.findByCode("FIRST50")).thenReturn(Optional.of(first));

        when(bookingRepository.existsByUserIdAndStatus(USER, BookingStatus.CONFIRMED)).thenReturn(true);
        assertReason(() -> service.checkUsable("FIRST50", money("2000"), USER), "FIRST_BOOKING_ONLY");

        when(bookingRepository.existsByUserIdAndStatus(USER, BookingStatus.CONFIRMED)).thenReturn(false);
        assertThat(service.checkUsable("FIRST50", money("2000"), USER).getCode()).isEqualTo("FIRST50");
    }

    // ----- preview and redeem -------------------------------------------------------------------------------------

    @Test
    void previewPricesSeatsOnTheServer() {
        UUID eventId = UUID.randomUUID();
        Seat a = TestFixtures.seat(eventId, "A", 1, SeatStatus.AVAILABLE);
        Seat b = TestFixtures.seat(eventId, "A", 2, SeatStatus.AVAILABLE);
        when(seatRepository.findByEventIdAndIdIn(eq(eventId), anyList())).thenReturn(List.of(a, b));
        when(couponRepository.findByCode("STAGE200")).thenReturn(Optional.of(coupon("STAGE200", DiscountType.FLAT, "200", null, "1500")));

        CouponPreviewResponse preview = service.preview(USER,
                new CouponPreviewRequest("stage200", eventId, List.of(a.getId(), b.getId())));

        assertThat(preview.subtotal()).isEqualByComparingTo("3000");
        assertThat(preview.discount()).isEqualByComparingTo("200");
        assertThat(preview.total()).isEqualByComparingTo("2800");
        verify(couponRepository, never()).redeem(any(), any());
    }

    @Test
    void redeemFailsWhenTheAtomicUpdateFindsNoUsesLeft() {
        Coupon limited = coupon("EARLYBIRD", DiscountType.PERCENT, "15", null, "0");
        limited.setUsageLimit(100);
        limited.setUsedCount(99);
        when(couponRepository.findByCode("EARLYBIRD")).thenReturn(Optional.of(limited));
        // Another checkout took the last use between our read and our UPDATE.
        when(couponRepository.redeem(limited.getId(), TestFixtures.NOW)).thenReturn(0);

        assertReason(() -> service.redeem("EARLYBIRD", money("1000"), USER), "COUPON_EXHAUSTED");
    }

    @Test
    void redeemReturnsTheDiscount() {
        Coupon flat = coupon("STAGE200", DiscountType.FLAT, "200", null, "0");
        when(couponRepository.findByCode("STAGE200")).thenReturn(Optional.of(flat));
        when(couponRepository.redeem(flat.getId(), TestFixtures.NOW)).thenReturn(1);

        CouponService.Redemption redemption = service.redeem("stage200", money("1600"), USER);
        assertThat(redemption.code()).isEqualTo("STAGE200");
        assertThat(redemption.discount()).isEqualByComparingTo("200");
    }

    private static void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String reason) {
        assertThatThrownBy(call).isInstanceOf(CouponException.class)
                .extracting(e -> ((CouponException) e).getReason()).isEqualTo(reason);
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    private static Coupon coupon(String code, DiscountType type, String value, String max, String minOrder) {
        return Coupon.builder()
                .id(UUID.randomUUID()).code(code).description(code).discountType(type)
                .discountValue(money(value)).maxDiscount(max == null ? null : money(max)).minOrderAmount(money(minOrder))
                .validFrom(TestFixtures.NOW.minus(Duration.ofDays(1))).validUntil(TestFixtures.NOW.plus(Duration.ofDays(30)))
                .active(true).build();
    }
}
