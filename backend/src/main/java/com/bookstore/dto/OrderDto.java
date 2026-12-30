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
        String buyerRemark,
        // 优惠与来源：discountAmount 为实际优惠金额（历史/未用券为 0）；source 为 NORMAL 或 SECKILL。
        double discountAmount,
        String couponId,
        String couponName,
        String source,
        String seckillRequestId
) {
    /** 兼容新增优惠/来源字段前的 17 参构造。 */
    public OrderDto(String id, LocalDateTime ordertime, double price, boolean state, String stateLabel,
                    String userId, String username, List<OrderItemDto> items,
                    String receiverName, String receiverPhone, String shippingAddress,
                    String status, String statusLabel, LocalDateTime shippedAt,
                    LocalDateTime completedAt, LocalDateTime cancelledAt, String buyerRemark) {
        this(id, ordertime, price, state, stateLabel, userId, username, items,
                receiverName, receiverPhone, shippingAddress, status, statusLabel,
                shippedAt, completedAt, cancelledAt, buyerRemark, 0.0, null, null, "NORMAL", null);
    }

    /** 兼容旧 12 参构造：按 state 推导 status。 */
    public OrderDto(String id, LocalDateTime ordertime, double price, boolean state, String stateLabel,
                    String userId, String username, List<OrderItemDto> items,
                    String receiverName, String receiverPhone, String shippingAddress) {
        this(id, ordertime, price, state, stateLabel, userId, username, items,
                receiverName, receiverPhone, shippingAddress,
                state ? "SHIPPED" : "PENDING", stateLabel, null, null, null, null,
                0.0, null, null, "NORMAL", null);
    }

    public record OrderItemDto(
            String id, String bookId, String bookName, String author, String image,
            double unitPrice, int quantity, double subtotal
    ) {}
}
