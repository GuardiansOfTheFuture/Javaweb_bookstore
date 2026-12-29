package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

/**
 * 缺货到货提醒订阅行（第 17 张表 stock_alert_subscription）。
 * user_id 与 book_id 均为软引用（无外键），与 user_favorite 风格一致：后台删书/删用户不被外键阻塞，
 * 「我的到货提醒」读取列表时过滤失效行并顺带清理残留。
 *
 * 唯一约束 (user_id, book_id) 保证同一用户对同一本书最多一行：
 * - 未通知订阅（notified_at 为空）重复订阅幂等，created_at 不变；
 * - 已通知订阅（notified_at 非空）在书再次缺货时重新订阅，重置 notified_at=null 并刷新 created_at；
 * - 到货通知成功发出后写 notified_at，记录保留供「我的到货提醒」展示「已通知」。
 */
@Entity
@Table(name = "stock_alert_subscription",
        uniqueConstraints = @UniqueConstraint(name = "stock_alert_subscription_user_book_UQ",
                columnNames = {"user_id", "book_id"}),
        indexes = {
                @Index(name = "stock_alert_subscription_user_id_idx", columnList = "user_id"),
                @Index(name = "stock_alert_subscription_book_id_idx", columnList = "book_id")
        })
public class StockAlertSubscriptionEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "book_id", length = 40, nullable = false)
    private String bookId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "notified_at")
    private LocalDateTime notifiedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getBookId() { return bookId; }
    public void setBookId(String bookId) { this.bookId = bookId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getNotifiedAt() { return notifiedAt; }
    public void setNotifiedAt(LocalDateTime notifiedAt) { this.notifiedAt = notifiedAt; }
}
