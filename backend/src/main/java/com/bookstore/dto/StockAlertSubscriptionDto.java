package com.bookstore.dto;

import com.bookstore.domain.StockAlertSubscriptionEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * 到货提醒订阅项（订阅响应与「我的到货提醒」列表共用）：
 * 实时平铺书名/封面/当前库存，订阅时间 createdAt、通知时间 notifiedAt 与是否已通知 notified，
 * 并带 subscribed（本人列表/订阅响应恒为 true，与取消响应的 StockAlertStatusDto 对齐）。
 * 不含 userId（归属只由登录会话决定，不下发）。
 */
public record StockAlertSubscriptionDto(
        String id,
        String bookId,
        String bookName,
        String image,
        Integer stock,
        @JsonProperty("subscribed") boolean subscribed,
        LocalDateTime createdAt,
        LocalDateTime notifiedAt,
        @JsonProperty("notified") boolean notified
) {
    /** 由订阅行 + 当前实时图书信息组装（stock 为 null/0/>0 原样返回，不缓存不编造）。 */
    public static StockAlertSubscriptionDto of(StockAlertSubscriptionEntity row,
                                               String bookName, String image, Integer stock) {
        return new StockAlertSubscriptionDto(row.getId(), row.getBookId(), bookName, image, stock,
                true, row.getCreatedAt(), row.getNotifiedAt(), row.getNotifiedAt() != null);
    }
}
