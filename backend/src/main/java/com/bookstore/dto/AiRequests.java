package com.bookstore.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AiRequests {
    private AiRequests() {}

    public record ChatRequest(
            @NotBlank(message = "请输入想问的问题")
            @Size(max = 500, message = "问题太长了，请控制在 500 字以内")
            String message
    ) {}

    public record ChatResponse(
            String answer,
            String mode, // "rag" (model called) | "retrieval-fallback" (no key / model unavailable)
            String query,
            List<KbSearchResponse.BookHit> books,
            List<KbSearchResponse.FaqHit> faqs,
            List<KbSearchResponse.BookHit> recommendations // 仅知识库零命中时的真实在售图书推荐，绝不混入 books 冒充命中
    ) {}
}
