package com.stagepass.exception;

/**
 * 422: the coupon can't be applied to this order. Deliberately not 409, because the checkout screen treats 409 as
 * "your seat hold was lost". A bad coupon leaves the seats held, so the user can simply remove it and pay.
 */
public class CouponException extends RuntimeException {

    private final String reason;

    public CouponException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }
}
