package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.MarketingDtos.CouponView;
import com.bookstore.dto.MarketingDtos.UserCouponView;
import com.bookstore.service.CouponService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/coupons")
public class CouponController {
    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping("/available")
    public ApiResponse<List<CouponView>> available() {
        return ApiResponse.ok(couponService.listAvailable());
    }

    @RequireAuth
    @GetMapping("/mine")
    public ApiResponse<List<UserCouponView>> mine(@RequestParam(required = false) String status) {
        return ApiResponse.ok(couponService.listMine(AuthContext.require().userId(), status));
    }

    @RequireAuth
    @GetMapping("/usable")
    public ApiResponse<List<UserCouponView>> usable() {
        return ApiResponse.ok(couponService.listUsable(AuthContext.require().userId()));
    }

    @RequireAuth
    @PostMapping("/{id}/claim")
    public ApiResponse<UserCouponView> claim(@PathVariable String id) {
        return ApiResponse.ok("领取成功，已放入你的券包",
                couponService.claim(AuthContext.require().userId(), id));
    }
}
