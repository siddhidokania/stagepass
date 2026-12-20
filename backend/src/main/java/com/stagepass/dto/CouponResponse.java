package com.stagepass.dto;

import com.stagepass.model.DiscountType;

import java.math.BigDecimal;
import java.time.Instant;

/** A public offer, as shown in the "Offers" list at checkout. */
public record CouponResponse(
        String code,
        String description,
        DiscountType discountType,
        BigDecimal discountValue,
        BigDecimal maxDiscount,
        BigDecimal minOrderAmount,
        boolean firstBookingOnly,
        Instant validUntil,
        /** Null when the code has no overall usage limit. */
        Integer usesLeft
) {
}
