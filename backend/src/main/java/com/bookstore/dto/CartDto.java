package com.bookstore.dto;

import java.util.List;

public record CartDto(
        String cartToken,
        List<CartItemDto> items,
        int totalQuantity,
        double totalPrice,
        /** 人话提示：失效书已过滤、或购物车数量超过已知库存。 */
        List<String> warnings
) {
    public static final double ZERO = 0.0;

    public CartDto(String cartToken, List<CartItemDto> items, int totalQuantity, double totalPrice) {
        this(cartToken, items, totalQuantity, totalPrice, List.of());
    }

    public static CartDto empty(String token) {
        return new CartDto(token, List.of(), 0, ZERO);
    }

    public record CartItemDto(
            String bookId, String name, String author,
            double unitPrice, String image, int quantity, double subtotal,
            /** NULL = 未维护/未知, 0 = 缺货, >0 = 在售库存。 */
            Integer stock
    ) {}
}
