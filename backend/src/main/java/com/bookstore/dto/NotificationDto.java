package com.bookstore.dto;

import com.bookstore.domain.UserNotificationEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/** 本人通知响应行：不下传 userId（归属只由登录会话决定）。 */
public record NotificationDto(
        String id,
        String type,
        String title,
        String content,
        String relatedOrderId,
        @JsonProperty("isRead") Boolean isRead,
        LocalDateTime createdAt,
        LocalDateTime readAt
) {
    public static NotificationDto from(UserNotificationEntity e) {
        return new NotificationDto(e.getId(), e.getType(), e.getTitle(), e.getContent(),
                e.getRelatedOrderId(), Boolean.TRUE.equals(e.getIsRead()), e.getCreatedAt(), e.getReadAt());
    }
}
