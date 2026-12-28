package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

/**
 * 读者评价行（第 12 张表）。user_id / book_id 均为软引用（无外键），
 * 与 user_favorite、cart_item.book_id、auth_session.user_id 风格一致：
 * 后台删除图书或用户行不会被评价行阻塞，公开接口对已删除图书直接 404。
 *
 * 唯一约束 (user_id, book_id) 保证一人一书一条评价（重复发表只更新原行）；
 * book_id 索引支撑按书查公开列表；username 是发表时的展示名快照，
 * 公开接口只回显该快照，绝不返回 user_id 等内部标识。
 */
@Entity
@Table(name = "book_review",
        uniqueConstraints = @UniqueConstraint(name = "book_review_user_book_UQ",
                columnNames = {"user_id", "book_id"}),
        indexes = @Index(name = "book_review_book_id_idx", columnList = "book_id"))
public class BookReviewEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    /** 展示名快照：只用于公开列表显示，不作为归属判定依据。 */
    @Column(name = "username", length = 40, nullable = false)
    private String username;

    @Column(name = "book_id", length = 40, nullable = false)
    private String bookId;

    @Column(name = "rating", nullable = false)
    private int rating;

    @Column(name = "content", length = 1000, nullable = false)
    private String content;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getBookId() { return bookId; }
    public void setBookId(String bookId) { this.bookId = bookId; }
    public int getRating() { return rating; }
    public void setRating(int rating) { this.rating = rating; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
