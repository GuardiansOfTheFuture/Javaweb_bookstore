package com.bookstore.dto;

import java.util.List;
import java.util.Map;

/**
 * GET /api/books/{bookId}/reviews 的公开响应（服务端分页 + 星级筛选）。
 * averageRating / reviewCount / ratingDistribution 永远是全量真实汇总（不受 rating 筛选与分页影响）：
 * 无评价时 averageRating=null（不编造 0 分）、reviewCount=0、分布各星级为 0。
 * reviews 只含当前页（updated_at 倒序、id 倒序兜底）；totalElements 是筛选后条数，
 * 与全量 reviewCount 区分。mine 为登录且本人已评价时的本人评价（不含 userId），
 * 未登录或未评价为 null，前端据此回填编辑框。ratingDistribution 键为 "1"~"5"，
 * 值为该星级真实条数（全量口径，含 0 的星级也出现）。
 */
public record BookReviewSummaryDto(
        Double averageRating,
        int reviewCount,
        List<BookReviewDto> reviews,
        int page,
        int size,
        long totalElements,
        int totalPages,
        BookReviewDto mine,
        Map<String, Long> ratingDistribution
) {
}
