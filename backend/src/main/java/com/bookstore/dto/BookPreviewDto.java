package com.bookstore.dto;

import java.util.List;

/**
 * 公开试读响应（GET /api/books/{id}/preview）。
 * content 仅包含试读上限内正文：完整可读章原样、跨界章截断、未解锁章恒为 ""，绝不返回上限外正文。
 * charCount 为该章完整正文字符数；readable=false 对应前端「购买后解锁」。
 */
public record BookPreviewDto(
        String bookId,
        int totalChapters,
        long totalChars,
        long previewLimitChars,
        int previewPercent,
        List<Chapter> chapters,
        boolean hasPreview
) {
    public record Chapter(
            int chapterNo,
            String title,
            String content,
            int charCount,
            boolean readable,
            boolean truncated
    ) {}
}
