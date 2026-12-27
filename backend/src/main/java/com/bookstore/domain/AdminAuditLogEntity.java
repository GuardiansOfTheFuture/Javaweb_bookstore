package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 后台操作审计行：只追加、只读查询，不提供删除/修改接口。
 * target_type / target_id 为软引用（无外键），与 cart_item.book_id、auth_session.user_id 一致：
 * 后台删除图书/FAQ 等对象不会因外键阻塞，审计行也不影响业务表。
 * summary 只记录书名/订单号/FAQ 问题摘要等人话关键信息，绝不写口令、令牌或密钥。
 */
@Entity
@Table(name = "admin_audit_log", indexes = @Index(name = "admin_audit_log_created_at_idx",
        columnList = "created_at"))
public class AdminAuditLogEntity {
    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "admin_username", length = 40, nullable = false)
    private String adminUsername;

    @Column(name = "action", length = 40, nullable = false)
    private String action;

    @Column(name = "target_type", length = 40, nullable = false)
    private String targetType;

    /** 可空：如封面上传没有对象 id。 */
    @Column(name = "target_id", length = 64)
    private String targetId;

    @Column(name = "summary", length = 500, nullable = false)
    private String summary;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getAdminUsername() { return adminUsername; }
    public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public String getTargetId() { return targetId; }
    public void setTargetId(String targetId) { this.targetId = targetId; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
