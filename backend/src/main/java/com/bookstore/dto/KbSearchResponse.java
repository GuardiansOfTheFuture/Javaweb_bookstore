package com.bookstore.dto;

import java.util.List;

/** Mirrors the legacy GET /client/KnowledgeSearchServlet JSON contract. */
public record KbSearchResponse(
        String query,
        String message,
        List<BookHit> books,
        List<FaqHit> faqs
) {
    /** stock is read live from book.stock: NULL=未维护/未知, 0=缺货, >0=在售库存；绝不编造。 */
    public record BookHit(
            String id, String name, String author, double price,
            Integer stock, String description, int score
    ) {}

    public record FaqHit(String question, String answer, int score) {}
}
