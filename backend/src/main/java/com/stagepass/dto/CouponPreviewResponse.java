package com.stagepass.dto;

import java.math.BigDecimal;

public record CouponPreviewResponse(
        String code,
        String description,
        BigDecimal subtotal,
        BigDecimal discount,
        BigDecimal total
) {
}
