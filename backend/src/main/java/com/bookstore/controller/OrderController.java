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
import com.bookstore.service.OrderCsvExporter;
import com.bookstore.service.OrderService;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

    /**
     * 导出本人订单 CSV：与「我的订单」列表同一 status/q 筛选口径（非法 status 400 人话），
     * 只导出登录用户自己的订单、不接受前端传 userId；不分页，最多 5000 单，
     * X-Export-Truncated 始终返回 true/false。固定路径 /export 由 Spring 字面量优先匹配，
     * 不会被 /{id} 当订单号吞掉。买家导出本人数据不记后台审计（审计只记管理员行为）。
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportMine(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        List<OrderDto> orders = orderService.listMyOrdersForExport(
                AuthContext.require().userId(), status, q);
        boolean truncated = orders.size() > OrderCsvExporter.EXPORT_MAX_ROWS;
        List<OrderDto> limited = truncated
                ? orders.stream().limit(OrderCsvExporter.EXPORT_MAX_ROWS).toList()
                : orders;
        byte[] body = OrderCsvExporter.toCsvBytes(limited);

        String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"my-orders-" + timestamp + ".csv\"");
        headers.set("X-Export-Truncated", String.valueOf(truncated));
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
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
