package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.CartRequests.CreateOrderRequest;
import com.bookstore.dto.OrderDto;
import com.bookstore.service.OrderService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequireAuth
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ApiResponse<OrderDto> create(
            @RequestHeader(value = "X-Cart-Token", required = false) String cartToken,
            @RequestBody(required = false) CreateOrderRequest request) {
        String token = request != null && request.cartToken() != null && !request.cartToken().isBlank()
                ? request.cartToken() : cartToken;
        return ApiResponse.ok("下单成功", orderService.createOrder(AuthContext.require().userId(), token));
    }

    @GetMapping
    public ApiResponse<List<OrderDto>> listMine() {
        return ApiResponse.ok(orderService.listMyOrders(AuthContext.require().userId()));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderDto> detail(@PathVariable String id) {
        var session = AuthContext.require();
        return ApiResponse.ok(orderService.getOrderForUser(id, session.userId(), session.admin()));
    }
}
