package com.bookstore.service;

/**
 * 秒杀异步落单消息。stockMode 决定失败时回滚 Redis 预扣还是数据库活动库存；
 * channel 记录实际 MQ 通道，便于落库排障。
 */
public record SeckillMessage(
        String requestId,
        String activityId,
        String userId,
        String bookId,
        int quantity,
        double unitPrice,
        String stockMode,
        String channel
) {
    public SeckillMessage withChannel(String actualChannel) {
        return new SeckillMessage(requestId, activityId, userId, bookId, quantity, unitPrice, stockMode, actualChannel);
    }
}
