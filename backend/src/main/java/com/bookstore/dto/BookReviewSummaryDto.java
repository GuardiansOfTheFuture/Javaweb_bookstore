package com.bookstore.dto;

import java.util.List;

/**
 * GET /api/books/{bookId}/reviews 的公开响应。
 * averageRating 为库中真实行按算术平均保留一位小数；无评价时为 null（不编造 0 分），
 * reviewCount 为真实条数，reviews 按 updated_at 倒序。
 */
public record BookReviewSummaryDto(Double averageRating, int reviewCount, List<BookReviewDto> reviews) {
}
