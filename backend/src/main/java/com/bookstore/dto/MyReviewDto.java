package com.bookstore.dto;

import com.bookstore.domain.BookReviewEntity;
import java.time.LocalDateTime;

/**
 * 「我的评价」列表行（GET /api/profile/reviews）：平铺实时书名/作者/封面与本人评分/内容/时间。
 * 不含 userId（归属只由登录会话决定，不下发），也不含 username 快照（本人列表无需展示）。
 */
public record MyReviewDto(
        String id,
        String bookId,
        String bookName,
        String author,
        String image,
        int rating,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static MyReviewDto of(BookReviewEntity row, String bookName, String author, String image) {
        return new MyReviewDto(row.getId(), row.getBookId(), bookName, author, image,
                row.getRating(), row.getContent(), row.getCreatedAt(), row.getUpdatedAt());
    }
}
