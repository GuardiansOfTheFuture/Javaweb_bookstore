package com.bookstore.dto;

import java.util.List;

/** Mirrors the legacy GET /client/KnowledgeSearchServlet JSON contract, extended with public preview hits. */
public record KbSearchResponse(
        String query,
        String message,
        List<BookHit> books,
        List<FaqHit> faqs,
        List<PreviewHit> previews
) {
    /** Backward-compatible 4-arg constructor (books + faqs only, empty preview hits). */
    public KbSearchResponse(String query, String message, List<BookHit> books, List<FaqHit> faqs) {
        this(query, message, books, faqs, List.of());
    }

    public KbSearchResponse {
        previews = previews == null ? List.of() : List.copyOf(previews);
    }

    /** stock is read live from book.stock: NULL=未维护/未知, 0=缺货, >0=在售库存；绝不编造。 */
    public record BookHit(
            String id, String name, String author, double price,
            Integer stock, String description, int score
    ) {}

    public record FaqHit(String question, String answer, int score) {}

    /**
     * 试读命中：source 固定为 "preview"；snippet 只取自 BookPreviewCalculator 截断后的公开可读正文，
     * 锁定章（购买后解锁）若仅标题命中则 snippet 为空串，绝不外泄上限外任何一个字。
     */
    public record PreviewHit(
            String source,
            String bookId,
            String bookName,
            int chapterNo,
            String chapterTitle,
            String snippet,
            int previewPercent,
            int score
    ) {}
}
