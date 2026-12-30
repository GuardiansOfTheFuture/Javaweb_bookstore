package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.BuyAgainDto;
import com.bookstore.dto.CartRequests.CreateOrderRequest;
import com.bookstore.dto.OrderDto;
import com.bookstore.dto.ShippingSnapshot;
import com.bookstore.service.AddressService;
import com.bookstore.service.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequireAuth
public class OrderController {
    private final OrderService orderService;
    private final AddressService addressService;

    public OrderController(OrderService orderService, AddressService addressService) {
        this.orderService = orderService;
        this.addressService = addressService;
    }

    @PostMapping
    public ApiResponse<OrderDto> create(
            @RequestHeader(value = "X-Cart-Token", required = false) String cartToken,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CreateOrderRequest request) {
        var session = AuthContext.require();
        // 先校验 Idempotency-Key 格式与买家备注（超长直接 400、整单不创建），再解析地址与创建订单。
        String normalizedKey = OrderService.normalizeIdempotencyKey(idempotencyKey);
        String buyerRemark = OrderService.normalizeBuyerRemark(request == null ? null : request.buyerRemark());
        String token = request != null && request.cartToken() != null && !request.cartToken().isBlank()
                ? request.cartToken() : cartToken;
        // 收货快照在订单创建之前只读解析：addressId 不是本人地址时直接 400，整单不创建，
        // 购物车与库存都不受影响；不传 addressId 时用默认地址 / 回退注册地址，旧流程不断。
        ShippingSnapshot snapshot = addressService.snapshotForOrder(session.userId(),
                request == null ? null : request.addressId());
        return ApiResponse.ok("下单成功",
                orderService.createOrder(session.userId(), token, snapshot, normalizedKey, buyerRemark,
                        request == null ? null : request.couponId()));
    }

    /**
     * 我的订单：服务端分页（page 默认 1、size 默认 10，钳制口径与图书列表一致）+ 可选 status 四态筛选
     * + 可选 q 关键词（订单号/书名子串）。只查本人订单，userId 只取登录态、不接受前端传 userId；
     * 未登录由类级 @RequireAuth 拦截 401，非法 status / 非数字 page、size 返回人话 400。
     */
    @GetMapping
    public ApiResponse<PageResponse<OrderDto>> listMine(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(orderService.listMyOrders(
                AuthContext.require().userId(), page, size, status, q));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderDto> detail(@PathVariable String id) {
        var session = AuthContext.require();
        return ApiResponse.ok(orderService.getOrderForUser(id, session.userId(), session.admin()));
    }

    /** 取消本人订单：PENDING 取消并同事务回补库存，已取消幂等返回，已发货/已完成 409。 */
    @PostMapping("/{id}/cancel")
    @RequireAuth
    public ApiResponse<OrderDto> cancel(@PathVariable String id) {
        return ApiResponse.ok("订单已取消，库存已回补",
                orderService.cancelOrder(id, AuthContext.require().userId()));
    }

    /** 确认收货：仅本人 SHIPPED 订单转为 COMPLETED；已 COMPLETED 幂等返回。 */
    @PostMapping("/{id}/confirm-receipt")
    @RequireAuth
    public ApiResponse<OrderDto> confirmReceipt(@PathVariable String id) {
        return ApiResponse.ok("已确认收货，订单已完成",
                orderService.confirmReceipt(id, AuthContext.require().userId()));
    }

    /**
     * 一键复购（再次购买）：只接收路径 id 与 X-Cart-Token 请求头（可空，空时服务端生成新 token 并在 cart.cartToken 带回），
     * 不接收请求体 userId/价格/数量；复购必须本人（管理员复购他人订单同样 403）。
     */
    @PostMapping("/{id}/buy-again")
    @RequireAuth
    public ApiResponse<BuyAgainDto> buyAgain(
            @PathVariable String id,
            @RequestHeader(value = "X-Cart-Token", required = false) String cartToken) {
        BuyAgainDto result = orderService.buyAgain(id, AuthContext.require().userId(), cartToken);
        String message = result.addedTotalQuantity() > 0
                ? "已加入购物车 " + result.addedTotalQuantity() + " 件"
                : "没有可加入的商品";
        return ApiResponse.ok(message, result);
    }
}
