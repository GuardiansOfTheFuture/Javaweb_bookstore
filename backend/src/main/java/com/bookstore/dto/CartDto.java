package com.bookstore.dto;

import java.util.List;

public record CartDto(
        String cartToken,
        List<CartItemDto> items,
        int totalQuantity,
        double totalPrice
) {
    public static final double ZERO = 0.0;

    public static CartDto empty(String token) {
        return new CartDto(token, List.of(), 0, ZERO);
    }

    public record CartItemDto(
            String bookId, String name, String author,
            double unitPrice, String image, int quantity, double subtotal
    ) {}
}
