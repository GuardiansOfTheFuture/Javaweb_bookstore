package com.bookstore.dto;

import java.util.List;

/** Mirrors the legacy GET /client/KnowledgeSearchServlet JSON contract. */
public record KbSearchResponse(
        String query,
        String message,
        List<BookHit> books,
        List<FaqHit> faqs
) {
    /** stock is always null: the book table has no stock column; never invent it. */
    public record BookHit(
            String id, String name, String author, double price,
            Integer stock, String description, int score
    ) {}

    public record FaqHit(String question, String answer, int score) {}
}
