package com.bookstore.dto;

/**
 * 相关推荐项：扁平包含 BookDto 的全部现有字段（含真实 averageRating / reviewCount），
 * 外加推荐理由 reason：SAME_AUTHOR / SAME_CATEGORY / POPULAR。
 * 单独建 DTO 而不改 BookDto，避免列表、详情、收藏、后台等现有 BookDto 响应多出 reason:null。
 */
public record RelatedBookDto(
        String id, String name, String author, double price,
        String image, String description, String categoryId, String categoryName,
        Integer stock,
        Double averageRating,
        long reviewCount,
        String reason
) {
    public static final String SAME_AUTHOR = "SAME_AUTHOR";
    public static final String SAME_CATEGORY = "SAME_CATEGORY";
    public static final String POPULAR = "POPULAR";

    public static RelatedBookDto of(BookDto book, String reason) {
        return new RelatedBookDto(book.id(), book.name(), book.author(), book.price(),
                book.image(), book.description(), book.categoryId(), book.categoryName(),
                book.stock(), book.averageRating(), book.reviewCount(), reason);
    }
}
