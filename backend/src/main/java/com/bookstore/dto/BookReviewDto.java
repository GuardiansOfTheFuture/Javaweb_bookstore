package com.bookstore.dto;

import com.bookstore.domain.BookReviewEntity;
import java.time.LocalDateTime;

/**
 * 公开评价列表行。刻意不含 userId / bookId 等内部标识：
 * 归属只由后端登录会话决定，username 仅为发表时的展示名快照。
 */
public record BookReviewDto(
        String id,
        String username,
        int rating,
        String content,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static BookReviewDto from(BookReviewEntity e) {
        return new BookReviewDto(e.getId(), e.getUsername(), e.getRating(), e.getContent(),
                e.getCreatedAt(), e.getUpdatedAt());
    }
}
