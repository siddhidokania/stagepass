package com.stagepass.controller;

import com.stagepass.dto.CouponPreviewRequest;
import com.stagepass.dto.CouponPreviewResponse;
import com.stagepass.dto.CouponResponse;
import com.stagepass.security.AuthenticatedUser;
import com.stagepass.service.CouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
@Tag(name = "Offers", description = "Coupon codes and discounts")
public class CouponController {

    private final CouponService couponService;

    @GetMapping
    @Operation(summary = "Offers that can be used right now")
    public List<CouponResponse> available() {
        return couponService.available();
    }

    @PostMapping("/preview")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Check a code against the seats in your cart and see the discounted total. Uses nothing up.")
    @ApiResponse(responseCode = "200", description = "The code applies; the body has the new total")
    @ApiResponse(responseCode = "422", description = "The code can't be used (details.reason says why)")
    public CouponPreviewResponse preview(@AuthenticationPrincipal AuthenticatedUser user,
                                         @Valid @RequestBody CouponPreviewRequest request) {
        return couponService.preview(user.id(), request);
    }
}
