package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.MarketingDtos.SeckillList;
import com.bookstore.dto.MarketingDtos.SeckillPurchaseView;
import com.bookstore.dto.MarketingRequests.SeckillPurchaseRequest;
import com.bookstore.service.SeckillService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seckill")
public class SeckillController {
    private final SeckillService seckillService;

    public SeckillController(SeckillService seckillService) {
        this.seckillService = seckillService;
    }

    /** 公开活动列表：返回实时剩余库存、状态、服务端时间与实际承接通道（redis/db + rabbitmq/local）。 */
    @GetMapping("/activities")
    public ApiResponse<SeckillList> list() {
        return ApiResponse.ok(seckillService.listPublic());
    }

    /** 抢购：先做库存预扣/排队，再异步创建订单；返回 requestId 供客户端轮询。 */
    @RequireAuth
    @PostMapping("/activities/{activityId}/purchase")
    public ApiResponse<SeckillPurchaseView> purchase(@PathVariable String activityId,
                                                     @Valid @RequestBody SeckillPurchaseRequest request) {
        return ApiResponse.ok("已进入秒杀队列",
                seckillService.purchase(AuthContext.require().userId(), activityId,
                        request.requestId(), request.quantity()));
    }

    @RequireAuth
    @GetMapping("/requests/{requestId}")
    public ApiResponse<SeckillPurchaseView> status(@PathVariable String requestId) {
        return ApiResponse.ok(seckillService.requestStatus(AuthContext.require().userId(), requestId));
    }
}
