package com.bookstore.dto;

import java.time.LocalDateTime;
import java.util.List;

public final class AiConversationDtos {
    private AiConversationDtos() {}

    public record ConversationSummary(
            String id,
            String title,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    /** 助手消息的结构化来源信息：从 ai_message.metadata_json 反序列化并随消息返回。 */
    public record MessageMeta(
            String query,
            List<KbSearchResponse.BookHit> books,
            List<KbSearchResponse.FaqHit> faqs,
            List<KbSearchResponse.BookHit> recommendations,
            List<KbSearchResponse.PreviewHit> previews
    ) {
        public MessageMeta {
            books = books == null ? List.of() : List.copyOf(books);
            faqs = faqs == null ? List.of() : List.copyOf(faqs);
            recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
            previews = previews == null ? List.of() : List.copyOf(previews);
        }
    }

    public record MessageView(
            String id,
            String role,
            String content,
            String mode,
            LocalDateTime createdAt,
            MessageMeta meta
    ) {}

    public record ConversationDetail(
            ConversationSummary conversation,
            List<MessageView> messages
    ) {}
}
