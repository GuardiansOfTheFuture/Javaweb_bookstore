package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.RequireAdmin;
import com.bookstore.dto.MarketingDtos.CouponView;
import com.bookstore.dto.MarketingDtos.SeckillActivityView;
import com.bookstore.dto.MarketingRequests.CouponCreateRequest;
import com.bookstore.dto.MarketingRequests.SeckillCreateRequest;
import com.bookstore.service.AdminAuditService;
import com.bookstore.service.CouponService;
import com.bookstore.service.SeckillService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 后台营销：秒杀活动创建/关停、优惠券发放；全部写操作只追加审计日志。 */
@RestController
@RequestMapping("/api/admin")
@RequireAdmin
public class AdminMarketingController {
    private final SeckillService seckillService;
    private final CouponService couponService;
    private final AdminAuditService auditService;

    public AdminMarketingController(SeckillService seckillService, CouponService couponService,
                                    AdminAuditService auditService) {
        this.seckillService = seckillService;
        this.couponService = couponService;
        this.auditService = auditService;
    }

    @GetMapping("/seckill/activities")
    public ApiResponse<List<SeckillActivityView>> listSeckill() {
        return ApiResponse.ok(seckillService.listAdmin());
    }

    @PostMapping("/seckill/activities")
    public ApiResponse<SeckillActivityView> createSeckill(@Valid @RequestBody SeckillCreateRequest request) {
        SeckillActivityView created = seckillService.createActivity(request);
        auditService.record("SECKILL_CREATE", "SECKILL", created.id(),
                "创建秒杀活动「" + created.title() + "」，预占库存 " + created.totalStock() + " 本");
        return ApiResponse.ok("秒杀活动已创建，库存已预占", created);
    }

    @PostMapping("/seckill/activities/{id}/close")
    public ApiResponse<SeckillActivityView> closeSeckill(@PathVariable String id) {
        SeckillActivityView closed = seckillService.closeBeforeStart(id);
        auditService.record("SECKILL_CLOSE", "SECKILL", id, "关停未开始的秒杀活动并归还预占库存");
        return ApiResponse.ok("活动已关停，预占库存已归还", closed);
    }

    @GetMapping("/coupons")
    public ApiResponse<List<CouponView>> listCoupons() {
        return ApiResponse.ok(couponService.listAdmin());
    }

    @PostMapping("/coupons")
    public ApiResponse<CouponView> createCoupon(@Valid @RequestBody CouponCreateRequest request) {
        CouponView created = couponService.create(request);
        auditService.record("COUPON_CREATE", "COUPON", created.id(),
                "发放优惠券「" + created.name() + "」，共 " + created.totalCount() + " 张");
        return ApiResponse.ok("优惠券已创建并开始发放", created);
    }
}
