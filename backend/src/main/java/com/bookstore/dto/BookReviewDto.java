package com.bookstore.dto;

import com.bookstore.domain.BookReviewEntity;
import java.time.LocalDateTime;

/**
 * 公开评价列表行。刻意不含 userId / bookId 等内部标识：
 * 归属只由后端登录会话决定，username 仅为发表时的展示名快照。
 * verifiedPurchase 为「已购评价」可信标识：作者在本店有该书的未取消订单
 * （status='CANCELLED' 排除、status=null 老行计入，与热销聚合口径一致）时为 true；
 * 未购买不禁止发表评价，只是没有此标，读者可据此分辨评价可信度。
 */
public record BookReviewDto(
        String id,
        String username,
        int rating,
        String content,
        boolean verifiedPurchase,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static BookReviewDto from(BookReviewEntity e) {
        return from(e, false);
    }

    public static BookReviewDto from(BookReviewEntity e, boolean verifiedPurchase) {
        return new BookReviewDto(e.getId(), e.getUsername(), e.getRating(), e.getContent(),
                verifiedPurchase, e.getCreatedAt(), e.getUpdatedAt());
    }
}
