package com.bookstore.dto;

import com.bookstore.domain.BookEntity;

/**
 * 书目 DTO。averageRating / reviewCount 由 book_review 真实行批量汇总填入，
 * 无评价时 averageRating=null（不编造 0 分）、reviewCount=0；口径与
 * GET /api/books/{bookId}/reviews 的读者评价区完全一致（一位小数，HALF_UP）。
 */
public record BookDto(
        String id, String name, String author, double price,
        String image, String description, String categoryId, String categoryName,
        Integer stock,
        /** 真实平均分（保留一位小数）；无评价时 null。 */
        Double averageRating,
        /** 真实评价条数；无评价时 0。 */
        long reviewCount
) {
    /** 裸 DTO：真实空状态默认值，实际响应应走 CatalogService 的批量汇总组装路径。 */
    public static BookDto from(BookEntity e) {
        return new BookDto(e.getId(), e.getName(), e.getAuthor(), e.getPrice(),
                e.getImage(), e.getDescription(), e.getCategoryId(), e.getCategoryName(),
                e.getStock(), null, 0L);
    }

    /** 用一次批量 GROUP BY 得到的真实汇总覆盖评分字段；不改变其它图书信息。 */
    public BookDto withRatingSummary(Double averageRating, long reviewCount) {
        return new BookDto(id, name, author, price, image, description, categoryId, categoryName,
                stock, averageRating, reviewCount);
    }
}
