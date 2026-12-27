package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

/**
 * 登录用户收藏行（第 11 张表）。user_id 与 book_id 均为软引用（无外键），
 * 与 cart_item.book_id / auth_session.user_id 风格一致：后台删除图书或用户行不会因外键阻塞，
 * 读取收藏列表时过滤失效行并顺带清理残留。
 *
 * 唯一约束 (user_id, book_id) 保证同一用户对同一本书最多一行（重复收藏幂等），
 * user_id 单独索引支撑按本人查列表；created_at 为收藏时间，列表按它倒序展示。
 */
@Entity
@Table(name = "user_favorite",
        uniqueConstraints = @UniqueConstraint(name = "user_favorite_user_book_UQ",
                columnNames = {"user_id", "book_id"}),
        indexes = @Index(name = "user_favorite_user_id_idx", columnList = "user_id"))
public class UserFavoriteEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "book_id", length = 40, nullable = false)
    private String bookId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getBookId() { return bookId; }
    public void setBookId(String bookId) { this.bookId = bookId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
