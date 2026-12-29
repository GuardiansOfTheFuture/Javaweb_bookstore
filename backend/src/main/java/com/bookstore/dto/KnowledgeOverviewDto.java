package com.bookstore.dto;

import java.util.List;

/**
 * 后台「知识库」维护区概览统计（全部真实聚合自本店数据库，绝不编造）：
 * - bookCount / categoryCount：书目数与分类数；
 * - faqCount / enabledFaqCount：FAQ 总数与启用条数；
 * - previewChapterCount / previewCoveredBookCount：试读章节总行数与覆盖的去重图书数；
 * - zeroResultWindowDays / zeroResultKeywordCount / zeroResultKeywords：
 *   近 zeroResultWindowDays 天 result_count=0 的去重关键词数与 Top10 明细（与既有零结果词接口同口径）。
 */
public record KnowledgeOverviewDto(
        long bookCount,
        long categoryCount,
        long faqCount,
        long enabledFaqCount,
        long previewChapterCount,
        long previewCoveredBookCount,
        int zeroResultWindowDays,
        long zeroResultKeywordCount,
        List<ZeroResultKeywordDto> zeroResultKeywords
) {
    public KnowledgeOverviewDto {
        zeroResultKeywords = zeroResultKeywords == null ? List.of() : List.copyOf(zeroResultKeywords);
    }
}
