package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 登录失败限流状态（第 10 张表）。只按用户名计数：用户名为主键，软引用、无外键，
 * 与 cart_item.book_id / auth_session.user_id / admin_audit_log.target_id 风格一致 ——
 * 用户行不存在也能记失败（防用户名枚举），删用户不阻塞。
 *
 * 只存用户名 / 失败次数 / 锁定到期时间 / 最近失败时间 / 行时间戳，
 * 绝不存口令明文或口令哈希尝试值。落库后服务重启不丢、多实例共享同一状态。
 */
@Entity
@Table(name = "login_attempt",
        indexes = @Index(name = "login_attempt_locked_until_idx", columnList = "locked_until"))
public class LoginAttemptEntity {
    @Id
    @Column(name = "username", length = 40, nullable = false)
    private String username;

    @Column(name = "failure_count", nullable = false)
    private int failureCount;

    /** 为空表示未锁定；到期后由 checkAllowed 丢弃该行、重新从 0 计数。 */
    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    @Column(name = "last_failed_at", nullable = false)
    private LocalDateTime lastFailedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public int getFailureCount() { return failureCount; }
    public void setFailureCount(int failureCount) { this.failureCount = failureCount; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }
    public LocalDateTime getLastFailedAt() { return lastFailedAt; }
    public void setLastFailedAt(LocalDateTime lastFailedAt) { this.lastFailedAt = lastFailedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
