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
        List<OrderItemDto> items,
        // 下单收货快照；历史订单（本功能上线前）三个字段均为 null，前端显示人话提示，不编造。
        String receiverName,
        String receiverPhone,
        String shippingAddress
) {
    public record OrderItemDto(
            String id, String bookId, String bookName, String author, String image,
            double unitPrice, int quantity, double subtotal
    ) {}
}
