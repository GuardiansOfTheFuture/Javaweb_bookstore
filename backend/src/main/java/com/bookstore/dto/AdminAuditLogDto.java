package com.bookstore.dto;

import com.bookstore.domain.AdminAuditLogEntity;
import java.time.LocalDateTime;

/** 审计只读查询的响应行；不含任何口令/令牌/密钥字段。 */
public record AdminAuditLogDto(
        String id,
        String adminUsername,
        String action,
        String targetType,
        String targetId,
        String summary,
        LocalDateTime createdAt
) {
    public static AdminAuditLogDto from(AdminAuditLogEntity e) {
        return new AdminAuditLogDto(e.getId(), e.getAdminUsername(), e.getAction(),
                e.getTargetType(), e.getTargetId(), e.getSummary(), e.getCreatedAt());
    }
}
