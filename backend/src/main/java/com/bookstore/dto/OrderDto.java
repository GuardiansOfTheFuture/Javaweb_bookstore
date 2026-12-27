package com.bookstore.dto;

import java.time.LocalDateTime;
import java.util.List;

public record OrderDto(
        String id,
        LocalDateTime ordertime,
        double price,
        boolean state,
        String stateLabel,
        String userId,
        String username,
        List<OrderItemDto> items
) {
    public record OrderItemDto(
            String id, String bookId, String bookName, String author, String image,
            double unitPrice, int quantity, double subtotal
    ) {}
}
