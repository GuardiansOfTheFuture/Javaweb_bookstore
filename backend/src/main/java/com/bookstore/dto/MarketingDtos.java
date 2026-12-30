package com.bookstore.dto;

import java.time.LocalDateTime;
import java.util.List;

public final class MarketingDtos {
    private MarketingDtos() {}

    public record SeckillActivityView(
            String id,
            String title,
            String description,
            String bookId,
            String bookName,
            String author,
            String image,
            double originalPrice,
            double seckillPrice,
            int totalStock,
            int stockLeft,
            int soldCount,
            int perUserLimit,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            String status,
            String statusLabel,
            LocalDateTime createdAt
    ) {}

    public record SeckillList(
            List<SeckillActivityView> items,
            LocalDateTime serverTime,
            String channel,
            String cacheBackend
    ) {}

    public record SeckillPurchaseView(
            String requestId,
            String activityId,
            String status,
            String statusLabel,
            String orderId,
            String message,
            String channel
    ) {}

    public record CouponView(
            String id,
            String name,
            String description,
            String type,
            double thresholdAmount,
            double value,
            int totalCount,
            int issuedCount,
            int remainingCount,
            int perUserLimit,
            LocalDateTime validFrom,
            LocalDateTime validUntil,
            String status,
            String phase,
            String phaseLabel,
            LocalDateTime createdAt
    ) {}

    public record UserCouponView(
            String id,
            String couponId,
            String name,
            String description,
            String type,
            double thresholdAmount,
            double value,
            String status,
            String statusLabel,
            LocalDateTime receivedAt,
            LocalDateTime usedAt,
            String orderId,
            LocalDateTime expiresAt,
            boolean usable
    ) {}
}
