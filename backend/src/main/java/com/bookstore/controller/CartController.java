package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.CartRequests.CartItemRequest;
import com.bookstore.dto.CartRequests.CartUpdateRequest;
import com.bookstore.service.CartService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
public class CartController {
    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public ApiResponse<CartDto> get(
            @RequestHeader(value = "X-Cart-Token", required = false) String token) {
        return ApiResponse.ok(cartService.getCart(token));
    }

    @PostMapping("/items")
    public ApiResponse<CartDto> add(
            @RequestHeader(value = "X-Cart-Token", required = false) String token,
            @Valid @RequestBody CartItemRequest request) {
        return ApiResponse.ok("已加入购物车", cartService.addItem(token, request.bookId(), request.quantity()));
    }

    @PutMapping("/items/{bookId}")
    public ApiResponse<CartDto> update(
            @RequestHeader(value = "X-Cart-Token", required = false) String token,
            @PathVariable String bookId,
            @Valid @RequestBody CartUpdateRequest request) {
        return ApiResponse.ok(cartService.updateItem(token, bookId, request.quantity()));
    }

    @DeleteMapping("/items/{bookId}")
    public ApiResponse<CartDto> remove(
            @RequestHeader(value = "X-Cart-Token", required = false) String token,
            @PathVariable String bookId) {
        return ApiResponse.ok(cartService.removeItem(token, bookId));
    }

    @DeleteMapping
    public ApiResponse<CartDto> clear(
            @RequestHeader(value = "X-Cart-Token", required = false) String token) {
        return ApiResponse.ok(cartService.clear(token));
    }
}
