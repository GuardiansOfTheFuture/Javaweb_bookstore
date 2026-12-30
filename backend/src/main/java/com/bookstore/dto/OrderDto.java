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
        String shippingAddress,
        // 订单状态机四态与流转时间戳；state 保留兼容并与 status 同步。
        String status,
        String statusLabel,
        LocalDateTime shippedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        // 买家下单备注（选填）；未填与历史订单为 null，前端无备注不占位。
        String buyerRemark
) {
    /** 兼容旧 12 参构造：按 state 推导 status。 */
    public OrderDto(String id, LocalDateTime ordertime, double price, boolean state, String stateLabel,
                    String userId, String username, List<OrderItemDto> items,
                    String receiverName, String receiverPhone, String shippingAddress) {
        this(id, ordertime, price, state, stateLabel, userId, username, items,
                receiverName, receiverPhone, shippingAddress,
                state ? "SHIPPED" : "PENDING", stateLabel, null, null, null, null);
    }

    public record OrderItemDto(
            String id, String bookId, String bookName, String author, String image,
            double unitPrice, int quantity, double subtotal
    ) {}
}
