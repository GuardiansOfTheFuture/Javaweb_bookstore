package com.bookstore.dto;

import java.time.LocalDateTime;

/** GET / DELETE 单本书到货提醒订阅状态：前端据此切换「到货提醒我 / 已订阅到货提醒（点击取消）」。 */
public record StockAlertStatusDto(
        String bookId,
        boolean subscribed,
        boolean notified,
        LocalDateTime notifiedAt,
        LocalDateTime createdAt
) {
    public static StockAlertStatusDto unsubscribed(String bookId) {
        return new StockAlertStatusDto(bookId, false, false, null, null);
    }
}
