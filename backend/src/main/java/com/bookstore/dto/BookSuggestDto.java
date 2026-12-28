package com.bookstore.dto;

import com.bookstore.domain.BookEntity;

/**
 * 搜索联想精简项：不含评分、库存与描述，imageUrl 复用现有 book.image 封面标识
 * （前端通过 coverUrl 转为 /api/images/{image}）。书名命中优先归为 TITLE。
 */
public record BookSuggestDto(
        String id, String name, String author, String categoryName,
        double price, String imageUrl, String matchType
) {
    public static final String TITLE = "TITLE";
    public static final String AUTHOR = "AUTHOR";

    public static BookSuggestDto of(BookEntity entity, String matchType) {
        return new BookSuggestDto(entity.getId(), entity.getName(), entity.getAuthor(),
                entity.getCategoryName(), entity.getPrice(), entity.getImage(), matchType);
    }
}
