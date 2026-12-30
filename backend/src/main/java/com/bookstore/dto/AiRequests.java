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

    /**
     * 流式问答请求：conversationId 为空时新建会话；guestId 仅匿名访客使用（登录用户以 JWT 归属为准）。
     * message 上限 500 字与同步接口保持一致。
     */
    public record StreamChatRequest(
            @NotBlank(message = "请输入想问的问题")
            @Size(max = 500, message = "问题太长了，请控制在 500 字以内")
            String message,
            @Size(max = 40, message = "会话标识过长")
            String conversationId,
            @Size(max = 64, message = "访客标识过长")
            String guestId
    ) {}

    public record ChatResponse(
            String answer,
            String mode, // "rag" (model called) | "retrieval-fallback" (no key / model unavailable)
            String query,
            List<KbSearchResponse.BookHit> books,
            List<KbSearchResponse.FaqHit> faqs,
            List<KbSearchResponse.BookHit> recommendations, // 仅知识库零命中时的真实在售图书推荐，绝不混入 books 冒充命中
            List<KbSearchResponse.PreviewHit> previews // 公开 10% 上限内的试读命中（source="preview"），可提示「可免费试读前10%」
    ) {
        /** Backward-compatible 6-arg constructor. */
        public ChatResponse(String answer, String mode, String query,
                            List<KbSearchResponse.BookHit> books,
                            List<KbSearchResponse.FaqHit> faqs,
                            List<KbSearchResponse.BookHit> recommendations) {
            this(answer, mode, query, books, faqs, recommendations, List.of());
        }

        public ChatResponse {
            previews = previews == null ? List.of() : List.copyOf(previews);
        }
    }
}
