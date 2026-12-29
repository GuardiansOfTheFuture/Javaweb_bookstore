package com.bookstore.dto;

import com.bookstore.domain.UserNotificationEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/** 本人通知响应行：不下传 userId（归属只由登录会话决定）；link 为可空跳转路径（如到货通知跳图书详情）。 */
public record NotificationDto(
        String id,
        String type,
        String title,
        String content,
        String relatedOrderId,
        @JsonProperty("isRead") Boolean isRead,
        LocalDateTime createdAt,
        LocalDateTime readAt,
        String link
) {
    /** 兼容既有 8 参直接构造的调用方：link 默认为 null。 */
    public NotificationDto(String id, String type, String title, String content,
                           String relatedOrderId, Boolean isRead,
                           LocalDateTime createdAt, LocalDateTime readAt) {
        this(id, type, title, content, relatedOrderId, isRead, createdAt, readAt, null);
    }

    public static NotificationDto from(UserNotificationEntity e) {
        return from(e, null);
    }

    public static NotificationDto from(UserNotificationEntity e, String link) {
        return new NotificationDto(e.getId(), e.getType(), e.getTitle(), e.getContent(),
                e.getRelatedOrderId(), Boolean.TRUE.equals(e.getIsRead()), e.getCreatedAt(), e.getReadAt(), link);
    }
}
